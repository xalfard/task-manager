package com.example.taskmanager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// Outbox tablosundaki olayları Kafka'ya taşır. Kafka kapalıysa olaylar tabloda bekler, kaybolmaz.
@Component
public class OutboxRelay {

    static final String TOPIC = "task-events";
    private static final long LOCK_KEY = 4711;
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private record Row(long id, long taskId, String payload) {
    }

    private final JdbcClient db;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;

    public OutboxRelay(JdbcClient db, KafkaTemplate<String, String> kafka, TransactionTemplate tx) {
        this.db = db;
        this.kafka = kafka;
        this.tx = tx;
    }

    // 3 partition = aynı consumer group içinde en fazla 3 tüketici paralel çalışabilir.
    @Bean
    static NewTopic taskEvents() {
        return TopicBuilder.name(TOPIC).partitions(3).replicas(1).build();
    }

    @Scheduled(fixedDelay = 500)
    void publish() {
        try {
            tx.executeWithoutResult(status -> publishBatch());
        } catch (Exception e) {
            log.warn("Outbox gönderilemedi, tekrar denenecek: {}", e.toString());
        }
    }

    private void publishBatch() {
        // Uygulamadan N kopya çalışıyor. Sıra bozulmasın diye aynı anda sadece biri gönderir.
        boolean locked = db.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY)
                .query(Boolean.class).single();
        if (!locked) {
            return;
        }
        List<Row> rows = db.sql("SELECT id, task_id, payload FROM outbox ORDER BY id LIMIT 100")
                .query(Row.class).list();
        if (rows.isEmpty()) {
            return;
        }
        // Key = taskId: aynı görevin olayları hep aynı partition'a gider, sıraları korunur.
        List<CompletableFuture<?>> sends = new ArrayList<>();
        for (Row row : rows) {
            sends.add(kafka.send(TOPIC, String.valueOf(row.taskId()), row.payload()));
        }
        CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new)).orTimeout(5, TimeUnit.SECONDS).join();

        // Tam bu noktada çökersek olay bir daha gönderilir (at-least-once). Tüketici bu yüzden idempotent.
        db.sql("DELETE FROM outbox WHERE id IN (:ids)")
                .param("ids", rows.stream().map(Row::id).toList())
                .update();
    }
}

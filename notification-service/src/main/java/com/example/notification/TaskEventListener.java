package com.example.notification;

import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.stereotype.Component;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.databind.ObjectMapper;

@Component
public class TaskEventListener {

    // Mesajın bizi ilgilendiren alanları. task-manager'ın sınıfını paylaşmıyoruz: servisler bağımsız kalsın.
    record TaskEvent(UUID eventId, String type, long taskId, String title, String assignee) {
    }

    private static final Logger log = LoggerFactory.getLogger(TaskEventListener.class);

    private final JdbcClient db;
    private final ObjectMapper json;

    public TaskEventListener(JdbcClient db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @KafkaListener(topics = "task-events")
    void on(ConsumerRecord<String, String> record) {
        TaskEvent event = json.readValue(record.value(), TaskEvent.class);
        String message = switch (event.type()) {
            case "TASK_CREATED" -> event.assignee() + " kişisine yeni görev: " + event.title();
            case "TASK_COMPLETED" -> "Görev tamamlandı: " + event.title();
            default -> throw new IllegalArgumentException("Bilinmeyen olay: " + event.type());
        };
        // Kafka aynı mesajı iki kez teslim edebilir. ON CONFLICT ikinciyi sessizce yok sayar (idempotent).
        int inserted = db.sql("""
                        INSERT INTO notifications (event_id, task_id, message) VALUES (:eventId, :taskId, :message)
                        ON CONFLICT (event_id) DO NOTHING""")
                .param("eventId", event.eventId())
                .param("taskId", event.taskId())
                .param("message", message)
                .update();
        log.info("partition={} offset={} {} -> {}", record.partition(), record.offset(), message,
                inserted == 1 ? "kaydedildi" : "tekrar, atlandı");
    }

    // İşlenemeyen mesaj 1 sn arayla 2 kez daha denenir, sonra task-events-dlt topic'ine taşınır.
    // Bu olmazsa tek bir bozuk mesaj arkasındakilerin hepsini bekletebilir.
    @Bean
    static DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafka) {
        return new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafka), new FixedBackOff(1000, 2));
    }
}

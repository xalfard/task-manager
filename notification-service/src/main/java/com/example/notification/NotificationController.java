package com.example.notification;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NotificationController {

    public record Notification(String message, OffsetDateTime createdAt) {
    }

    private final JdbcClient db;

    public NotificationController(JdbcClient db) {
        this.db = db;
    }

    @GetMapping("/notifications")
    public List<Notification> list(@RequestParam long taskId) {
        return db.sql("SELECT message, created_at FROM notifications WHERE task_id = :taskId ORDER BY created_at")
                .param("taskId", taskId)
                .query(Notification.class).list();
    }
}

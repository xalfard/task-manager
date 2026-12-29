package com.example.taskmanager;

import java.util.UUID;

// Kafka'ya giden mesajın sözleşmesi. eventId sayesinde tüketici aynı olayı ikinci kez görünce tanır.
public record TaskEvent(UUID eventId, String type, long taskId, String title, String assignee) {

    static TaskEvent of(String type, Task task) {
        return new TaskEvent(UUID.randomUUID(), type, task.id(), task.title(), task.assignee());
    }
}

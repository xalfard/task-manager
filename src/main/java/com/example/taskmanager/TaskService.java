package com.example.taskmanager;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class TaskService {

    private final JdbcClient db;
    private final ObjectMapper json;

    public TaskService(JdbcClient db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    // @Transactional = BEGIN ... COMMIT. Görev ve olayı ya birlikte kaydolur ya da hiç kaydolmaz.
    @Transactional
    public Task create(String title, String assignee) {
        Task task = db.sql("INSERT INTO tasks (title, assignee) VALUES (:title, :assignee) RETURNING *")
                .param("title", title)
                .param("assignee", assignee)
                .query(Task.class).single();
        addToOutbox(TaskEvent.of("TASK_CREATED", task));
        return task;
    }

    @Transactional
    public Task complete(long id) {
        // "AND NOT done": aynı istek iki kez gelirse ikinci bir olay üretilmez (idempotent).
        return db.sql("UPDATE tasks SET done = true WHERE id = :id AND NOT done RETURNING *")
                .param("id", id)
                .query(Task.class).optional()
                .map(task -> {
                    addToOutbox(TaskEvent.of("TASK_COMPLETED", task));
                    return task;
                })
                .orElseGet(() -> get(id));
    }

    public Task get(long id) {
        return db.sql("SELECT * FROM tasks WHERE id = :id").param("id", id)
                .query(Task.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Görev yok: " + id));
    }

    public List<Task> findByAssignee(String assignee) {
        return db.sql("SELECT * FROM tasks WHERE assignee = :assignee ORDER BY id DESC LIMIT 50")
                .param("assignee", assignee)
                .query(Task.class).list();
    }

    private void addToOutbox(TaskEvent event) {
        db.sql("INSERT INTO outbox (task_id, payload) VALUES (:taskId, :payload)")
                .param("taskId", event.taskId())
                .param("payload", json.writeValueAsString(event))
                .update();
    }
}

package com.example.taskmanager;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// Controller sadece HTTP'yi bilir: isteği al, service'e ver, cevabı dön. İş kuralı burada durmaz.
@RestController
@RequestMapping("/tasks")
public class TaskController {

    public record CreateTaskRequest(@NotBlank String title, @NotBlank String assignee) {
    }

    private final TaskService tasks;
    private final NotificationClient notifications;

    public TaskController(TaskService tasks, NotificationClient notifications) {
        this.tasks = tasks;
        this.notifications = notifications;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Task create(@Valid @RequestBody CreateTaskRequest request) {
        return tasks.create(request.title(), request.assignee());
    }

    @GetMapping
    public List<Task> list(@RequestParam String assignee) {
        return tasks.findByAssignee(assignee);
    }

    @GetMapping("/{id}")
    public Task get(@PathVariable long id) {
        return tasks.get(id);
    }

    @PostMapping("/{id}/complete")
    public Task complete(@PathVariable long id) {
        return tasks.complete(id);
    }

    // Bilgi başka bir serviste. Oraya senkron HTTP ile gidiyoruz, bu yüzden circuit breaker gerekiyor.
    @GetMapping("/{id}/notifications")
    public NotificationClient.Result notifications(@PathVariable long id) {
        return notifications.forTask(id);
    }
}

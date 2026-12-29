package com.example.taskmanager;

import java.time.OffsetDateTime;

public record Task(long id, String title, String assignee, boolean done, OffsetDateTime createdAt) {
}

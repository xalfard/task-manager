CREATE TABLE notifications (
    event_id   UUID PRIMARY KEY, -- aynı olay iki kez yazılamaz
    task_id    BIGINT      NOT NULL,
    message    TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX notifications_task_id ON notifications (task_id);

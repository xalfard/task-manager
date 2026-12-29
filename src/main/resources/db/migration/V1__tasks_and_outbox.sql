CREATE TABLE tasks (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title      TEXT        NOT NULL,
    assignee   TEXT        NOT NULL,
    done       BOOLEAN     NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- assignee için bilerek index YOK. Yokluğunun bedelini Lab 2'de ölçüyoruz.

-- Outbox: Kafka'ya gidecek olaylar önce buraya, görevle AYNI transaction'da yazılır.
CREATE TABLE outbox (
    id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    task_id  BIGINT NOT NULL,
    payload  TEXT   NOT NULL
);

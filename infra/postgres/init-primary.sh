# Primary ilk kez açılırken bir kez çalışır.
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" <<SQL
CREATE DATABASE notifications;
CREATE ROLE replicator WITH REPLICATION LOGIN PASSWORD 'replicator';
SQL
# Replica'nın WAL akışına bağlanmasına izin ver.
echo "host replication replicator all scram-sha-256" >> "$PGDATA/pg_hba.conf"

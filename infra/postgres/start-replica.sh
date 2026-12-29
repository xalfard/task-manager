#!/bin/sh
set -e
# İlk açılışta primary'nin birebir kopyasını al. -R: "standby olarak başla, WAL'ı şuradan al" ayarını yazar.
if [ ! -s "$PGDATA/PG_VERSION" ]; then
  PGPASSWORD=replicator pg_basebackup -h db -U replicator -D "$PGDATA" -R -X stream
  chmod 700 "$PGDATA"
fi
exec postgres

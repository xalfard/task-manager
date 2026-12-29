#!/usr/bin/env bash
# Sistemin arızalara dayandığını otomatik doğrular. Önce: docker compose up -d --build --wait
set -euo pipefail
cd "$(dirname "$0")/.."
URL=http://localhost:8080
trap 'docker compose unpause notification >/dev/null 2>&1 || true; docker compose start >/dev/null 2>&1 || true' EXIT

create() { curl -fsS "$URL/tasks" -H 'Content-Type: application/json' -d "{\"title\":\"$1\",\"assignee\":\"smoke\"}" | sed 's/.*"id":\([0-9]*\).*/\1/'; }
ok()     { echo "OK   $1"; }
fail()   { echo "HATA $1"; exit 1; }
# İçerik görünene kadar en fazla 40 sn bekle: bekle <görevId> <aranan metin>
wait_for() { for _ in $(seq 40); do curl -fsS "$URL/tasks/$1/notifications" | grep -q "$2" && return 0; sleep 1; done; return 1; }

# Yeni açılan kopya nginx'te 5 sn cezalı kalabilir, o yüzden ikisi de görünene kadar bekle.
hosts() { for _ in 1 2 3 4; do curl -fsS -o /dev/null -D - "$URL/hello" | grep -i x-instance; done | sort -u | wc -l; }
for _ in $(seq 20); do n=$(hosts); [ "$n" = 2 ] && break; sleep 1; done
[ "$n" = 2 ] && ok "load balancer iki kopyaya da dağıtıyor" || fail "load balancer"

id=$(create "normal akış")
wait_for "$id" "normal akış" && ok "olay Kafka üzerinden bildirime dönüştü" || fail "Kafka akışı"

docker compose stop -t 5 app1 >/dev/null 2>&1
for _ in 1 2 3 4; do curl -fsS "$URL/hello" >/dev/null || fail "app1 kapalıyken istek düştü"; done
ok "app1 kapalıyken istekler cevaplanıyor"

docker compose stop -t 5 kafka >/dev/null 2>&1
id=$(create "kafka kapalı")
docker compose start kafka >/dev/null 2>&1
wait_for "$id" "kafka kapalı" && ok "Kafka kapalıyken oluşan olay kaybolmadı (outbox)" || fail "outbox"

docker compose pause notification >/dev/null 2>&1
seen=""; for _ in $(seq 7); do seen+=$(curl -fsS "$URL/tasks/$id/notifications"); done
grep -q "devre açık" <<<"$seen" && ok "circuit breaker açıldı" || fail "circuit breaker açılmadı"
docker compose unpause notification >/dev/null 2>&1
wait_for "$id" '"live"' && ok "circuit breaker kendiliğinden kapandı" || fail "circuit breaker kapanmadı"
echo "Hepsi geçti."

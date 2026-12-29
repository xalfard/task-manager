# Büyük Resim — Üretim sistemi uygulamalı

> **Önceki:** [Modül 0](00-backend-nedir.md) · [↩ Ders defteri](README.md)

Bu sayfada her teknoloji bir **sorunla** başlar, sonra o sorunu kendi uygulamamızda canlandırırız.
Çıktılar bu projede gerçekten alındı. Süreler sende farklı olabilir.

## 1. Sistem

```mermaid
flowchart LR
    C[Client] --> LB["nginx<br/>load balancer"]
    LB --> A1[task-manager 1]
    LB --> A2[task-manager 2]
    A1 & A2 -->|"görev + outbox<br/>tek transaction"| DB[(PostgreSQL<br/>primary)]
    DB -->|WAL akışı| R[(PostgreSQL<br/>replica)]
    A1 & A2 -->|outbox relay| K[["Kafka<br/>task-events"]]
    K --> N[notification-service]
    N --> NDB[(notifications DB)]
    A1 & A2 -->|"HTTP + circuit breaker"| N
```

`notification-service`'e **iki farklı yoldan** gidiyoruz ve asıl ders bu farkta:

| Yol | Ne zaman | Karşı taraf kapalıysa |
|---|---|---|
| Kafka (asenkron) | "Şu oldu, haberin olsun." Cevap beklemiyorum. | Mesaj bekler, servis açılınca işlenir |
| HTTP (senkron) | "Bana şu bilgiyi ver." Cevap şimdi lazım. | Ben de etkilenirim, bu yüzden circuit breaker var |

### Ne nerede çalışır?

| Parça | Hangi sorunu çözer | Nerede durur | Bizde (yerel) | OpenShift'te |
|---|---|---|---|---|
| Load balancer | Tek sunucu yetmez ya da ölür | Uygulamanın **önünde**, ayrı süreç | [`nginx.conf`](../infra/nginx/nginx.conf) | Route + Service (hazır gelir) |
| Circuit breaker | Yavaş servis beni de kilitler | Uygulamanın **içinde**, çağıran tarafta bir kütüphane | [`NotificationClient`](../src/main/java/com/example/taskmanager/NotificationClient.java) | Aynı kod |
| Kafka | Servisler birbirini beklemesin | Ayrı küme (canlıda en az 3 broker) | `kafka` container'ı | Operator (Strimzi / AMQ Streams) |
| PostgreSQL | Kalıcı ve tutarlı veri | Ayrı sunucu + replica | `db`, `db-replica` | Operator (CloudNativePG vb.) ya da yönetilen servis |
| OpenShift | Bunları kim çalıştırıp ayakta tutacak | Sunucuların **üstünde**, hepsinin altında | Karşılığı Docker Compose | — |

## 2. Çalıştır

Gerekenler: JDK 21, Maven, Docker.

```bash
mvn package && mvn -f notification-service/pom.xml package
docker compose up -d --build --wait
./labs/smoke.sh          # her şey yerinde mi? (yaklaşık 1 dk, parçaları kapatıp açar)
```

Deneylerde kullanılacak kısayollar:

```bash
yeni() { curl -s localhost:8080/tasks -H 'Content-Type: application/json' -d "{\"title\":\"$1\",\"assignee\":\"mehmet\"}"; echo; }
sql()  { docker compose exec -T db psql -U app tasks -c "$1"; }
```

Kapatmak için `docker compose down`. `-v` eklersen veriler de silinir.

## 3. Bir isteğin yolculuğu

`yeni "Kafka öğren"` yazdığında:

1. nginx sıradaki kopyayı seçer (round-robin).
2. [`TaskController`](../src/main/java/com/example/taskmanager/TaskController.java) girdiyi kontrol eder, başlık boşsa 400 döner.
3. [`TaskService`](../src/main/java/com/example/taskmanager/TaskService.java) **tek transaction'da** iki satır yazar: `tasks` ve `outbox`.
4. COMMIT'te WAL diske iner, client 201 alır. Client'ın işi burada bitti.
5. [`OutboxRelay`](../src/main/java/com/example/taskmanager/OutboxRelay.java) yarım saniyede bir outbox'a bakar, olayı Kafka'ya gönderir, satırı siler.
6. [`TaskEventListener`](../notification-service/src/main/java/com/example/notification/TaskEventListener.java) olayı okur, kendi veritabanına yazar.

**Neden doğrudan Kafka'ya yazmadık?** Veritabanı ile Kafka ortak bir transaction paylaşmaz. COMMIT'ten sonra, Kafka'ya göndermeden önce çökersek görev var ama olay yok olurdu. Buna *dual write* problemi denir, çözümün adı **transactional outbox**.

---

## 4. Deneyler

### Lab 1 — Load balancer: bir kopya ölünce

```bash
for i in 1 2 3 4; do curl -si localhost:8080/hello | grep X-Instance; done   # app1, app2, app1, app2
docker compose stop app1
for i in 1 2 3 4; do curl -s -o /dev/null -w '%{http_code} %{time_total}s\n' localhost:8080/hello; done
docker compose start app1
```
```
200 1.004s   ← nginx app1'i denedi, 1 sn bekledi, app2'ye geçti
200 0.002s   ← app1 artık 5 sn devre dışı
```
- **Ders 1:** Kopyalar **stateless** olmalı. Oturumu app1'in belleğinde tutsaydık kullanıcı app2'ye düşünce çıkış yapmış görünürdü.
- **Ders 2:** nginx sunucuya ulaşmış bir POST'u otomatik tekrar denemez, çünkü görev iki kez oluşabilirdi. Neyin tekrar denenebileceğini **idempotency** belirler.
- **Gerçek hata:** İlk config nginx'e adresleri DNS'ten dinamik çözdürüyordu. İstek ölü app1'i beklerken liste yenilenince nginx app2'yi denemeden **504** döndü. Smoke testi yakaladı, adresleri sabitledik. Sonra app1 iki kez kapatılıp açılırken atılan 612 isteğin 612'si 200 döndü.

### Lab 2 — Index

```bash
sql "INSERT INTO tasks(title,assignee) SELECT 'görev '||n, 'user'||(n%10000) FROM generate_series(1,1000000) n; "
sql "ANALYZE tasks"
sql "EXPLAIN ANALYZE SELECT * FROM tasks WHERE assignee='user42' ORDER BY id DESC LIMIT 50"
sql "CREATE INDEX CONCURRENTLY tasks_assignee ON tasks(assignee, id)"
sql "EXPLAIN ANALYZE SELECT * FROM tasks WHERE assignee='user42' ORDER BY id DESC LIMIT 50"
```

| | Plan | Süre |
|---|---|---|
| Önce | Parallel Seq Scan, 1 milyon satırı okudu | 26 ms |
| Sonra | Index Scan Backward, 50 satır okudu | 0,2 ms |

- Kolon sırası önemli: `(assignee, id)` hem filtreyi hem sıralamayı karşılar, planda `Sort` adımı kalmadı.
- `CONCURRENTLY` olmadan index kurulurken tabloya yazılamaz. Canlıda bu bir kesintidir.
- 26 ms tek kullanıcıda az görünür. Saniyede 100 istek gelirse veritabanının CPU'sunu bitirir.

### Lab 3 — MVCC: kim kimi bekler?

```bash
docker compose exec -T db psql -U app tasks <<< "BEGIN; UPDATE tasks SET title='yeni' WHERE id=1; SELECT pg_sleep(10); COMMIT;" &
sleep 1
sql "SELECT ctid,xmin,xmax,title FROM tasks WHERE id=1"      # hemen döner, ESKİ değeri görür
time sql "UPDATE tasks SET title='ikinci' WHERE id=1"        # ilk transaction bitene kadar BEKLER
```
- Okuyan yazanı beklemedi, ama **aynı satıra yazan iki işlem birbirini bekler**. MVCC kilitleri tamamen kaldırmaz.
- `ctid` değişti: UPDATE satırın yeni bir kopyasını yazdı. Eskisini VACUUM temizler.

### Lab 4 — Kafka: tüketici ya da Kafka kapalıyken

```bash
docker compose stop notification
yeni "servis kapalıyken"                                # yine 201
docker compose start notification && sleep 10
curl -s localhost:8080/tasks/ID/notifications           # ID yerine dönen id. Bildirim gelmiş.

docker compose stop kafka
yeni "kafka kapalıyken"                                 # yine 201!
sql "SELECT * FROM outbox"                              # olay burada bekliyor
docker compose start kafka && sleep 15
sql "SELECT * FROM outbox"                              # boşaldı
```

Kim nerede kaldı, kaç mesaj geride (**consumer lag**, canlıda en çok izlenen Kafka metriği):
```bash
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group notification-service
```

| Kavram | Bizdeki karşılığı |
|---|---|
| Topic / partition | `task-events`, 3 partition |
| Key | `taskId`: aynı görevin olayları aynı partition'da, sırası korunur. **Topic genelinde sıra garantisi yoktur.** |
| Consumer group | `--scale notification=3` dersen 3 partition paylaşılır. 4. kopya boş durur. |
| At-least-once | Aynı mesaj iki kez gelebilir. `event_id PRIMARY KEY` + `ON CONFLICT DO NOTHING` ikinciyi yutar. |
| Dead letter topic | Bozuk mesaj 2 kez daha denenir, sonra `task-events-dlt`'ye gider ve arkasındakileri bekletmez. |

Bozuk mesajı dene:
```bash
echo bozuk | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic task-events
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic task-events-dlt --from-beginning --timeout-ms 8000
```

### Lab 5 — Circuit breaker: yavaş servis

`pause` servisi öldürmez, **dondurur**. Bağlantı açılır ama cevap gelmez. Gerçek hayattaki en kötü arıza budur.

```bash
docker compose stop app1                 # her kopyanın kendi devresi var, tek kopyayla izlemek kolay
docker compose pause notification
for i in $(seq 7); do curl -s -w ' %{time_total}s\n' localhost:8080/tasks/1/notifications; done
docker compose unpause notification && sleep 11
curl -s localhost:8080/tasks/1/notifications
docker compose logs app2 | grep "Circuit breaker"
docker compose start app1
```
```
fallback: çağrı başarısız                        1.009s   ← timeout
fallback: çağrı başarısız                        1.004s
fallback: çağrı başarısız                        1.007s
fallback: devre açık, istek hiç gönderilmedi     0.003s   ← devre AÇIK
...
CLOSED → OPEN → HALF_OPEN → CLOSED                        ← kendiliğinden toparlandı
```
- **Neden önemli?** Tomcat'in varsayılan 200 thread'i var. Hepsi donmuş servisi beklerse `/hello` bile cevap veremez. Buna *cascading failure* denir.
- Önce **timeout**, sonra circuit breaker. Timeout'suz circuit breaker işe yaramaz, çünkü donmuş çağrı hiç "başarısız" olmaz.

### Lab 6 — Replication

```bash
docker compose exec db-replica psql -h 127.0.0.1 -U app tasks -c "DELETE FROM tasks"
# ERROR: cannot execute DELETE in a read-only transaction

sql "CREATE TABLE silinecek(i int)"; sql "DROP TABLE silinecek"    # DROP da anında replica'ya gider
```
**Replica yedek değildir.** Yanlışlıkla çalışan `DROP TABLE` saniyeden kısa sürede replica'ya da ulaşır. Yedek = ayrı yerde `pg_basebackup` + WAL arşivi (PITR), ve geri yüklemesi **denenmiş** olmalı.

Senkron modun bedeli:
```bash
sql "ALTER SYSTEM SET synchronous_standby_names='*'"; sql "SELECT pg_reload_conf()"
docker compose stop db-replica
timeout 5 docker compose exec -T db psql -U app tasks -c "UPDATE tasks SET title='x' WHERE id=2"   # COMMIT asılı kalır
docker compose start db-replica
sql "ALTER SYSTEM RESET synchronous_standby_names"; sql "SELECT pg_reload_conf()"
```
Tek senkron replica ölünce **primary de yazamaz hale gelir**. Bu yüzden canlıda `ANY 1 (r1, r2)` gibi en az iki aday verilir.

> Uygulamamız replica'dan okumuyor. Okusaydı "görevi oluşturdum ama listede yok" sorunuyla (replication lag) uğraşmamız gerekirdi.

---

## 5. OpenShift

**Kubernetes:** "Şu image'dan 2 kopya çalışsın" dersin, o durumu sürekli korur.
**OpenShift:** Red Hat'in Kubernetes dağıtımı. Üstüne Route, image registry, build, web konsolu ve sıkı güvenlik varsayılanları ekler.

| Compose'da | OpenShift'te | Dosya |
|---|---|---|
| `app1`, `app2` | Deployment, `replicas: 2` | [`task-manager.yaml`](../openshift/task-manager.yaml) |
| `notification` ismiyle erişim | Service | [`notification-service.yaml`](../openshift/notification-service.yaml) |
| `lb` (nginx) | Route → Service | [`route.yaml`](../openshift/route.yaml) |
| `environment:` | ConfigMap + Secret | [`config.yaml`](../openshift/config.yaml) |
| `healthcheck:` | startup / readiness / liveness probe | |
| Elle `stop` / `start` | Otomatik: pod ölünce yenisi açılır, yük artınca HPA kopya ekler | |

**En sık yapılan iki hata:**
1. **Liveness'ı veritabanına bağlamak.** Veritabanı 10 sn giderse bütün pod'lar aynı anda yeniden başlar, küçük arıza büyür. Liveness = "süreç kilitlendi mi?", readiness = "trafik alabilir mi?".
2. **Image'ı root varsayarak yazmak.** OpenShift container'ı rastgele bir kullanıcı ID'siyle çalıştırır, Docker'da çalışan image orada "permission denied" verebilir. Bizim image'ı `1000650000` ID'siyle denedik, açılıyor.

### Kurulum sırası

Ücretsiz deneme: [Developer Sandbox](https://developers.redhat.com/developer-sandbox) ya da kendi bilgisayarında OpenShift Local (yaklaşık 11 GB boş RAM ister).

```bash
oc login ...
oc new-project task-manager        # Sandbox'ta proje açamazsın: verileni kullan, YAML'lardaki image yolunu ona göre değiştir

# 1) Altyapı: konsolda OperatorHub'dan PostgreSQL ve Kafka operator'ü.
#    Beklediğimiz Service adları: postgres-rw ve kafka-kafka-bootstrap. Farklıysa YAML'ları güncelle.
#    "tasks" ve "notifications" veritabanlarını oluştur.

# 2) Image'lar
for s in task-manager notification-service; do oc new-build --name $s --binary --strategy=docker; done
oc start-build task-manager --from-dir=. --follow
oc start-build notification-service --from-dir=notification-service --follow

# 3) Uygulama (önce config.yaml'daki parolayı değiştir, ama commit'leme)
oc apply -f openshift/
oc get pods -w
curl https://$(oc get route task-manager -o jsonpath='{.spec.host}')/hello
```

**Neyi denedik, neyi denemedik:** Deployment, Service, HPA, ConfigMap ve Secret'ı gerçek bir Kubernetes API sunucusu doğruladı (`--dry-run=server`). `route.yaml` ve yukarıdaki `oc` adımları **gerçek bir OpenShift'te henüz çalıştırılmadı**.

---

## 6. Slaytlardaki düzeltmeler

Slaytlar genel hatlarıyla doğru, ama şunları böyle ezberlersen mülakatta ya da canlıda takılırsın:

| Slayt | Diyor ki | Doğrusu |
|---|---|---|
| 1 Architecture | "Crashes stay isolated" | Bir backend **çökerse** postmaster paylaşılan bellek bozulmuş olabilir diye **herkesin** bağlantısını koparır ve crash recovery yapar. `kill -9` ile denedik: ilgisiz bir oturum da düştü. Sıradan SQL hataları ise gerçekten izole kalır. |
| 2 MVCC | "Kilitlemek yerine" versiyon tutar | Okuma-yazma için doğru. Aynı satıra yazan iki işlem yine kilit bekler (Lab 3). |
| 2 MVCC | "Her transaction kendi snapshot'ını okur" | Varsayılan Read Committed'da snapshot **her sorguda** yenilenir. Transaction boyu sabit snapshot Repeatable Read'dedir. |
| 2 MVCC | `xmax` = güncelleyen TX | Silen ya da satırı kilitleyen TX de olabilir. |
| 4 WAL | Önce WAL diske, sonra RAM | Önce RAM'deki sayfa ve WAL buffer'ı değişir, **COMMIT'te** WAL diske iner. Kural: WAL, ilgili *veri sayfasından* önce diske iner. |
| 4 WAL | fsync'i WAL Writer yapar | Senkron commit'te genelde COMMIT eden backend kendisi yapar. |
| 6 Replication | Async / Sync / Logical üç ayrı mod | İki ayrı eksen: physical–logical ve sync–async. Logical da senkron olabilir. |
| 6 Replication | "Backup için" | Replica yedek değildir (Lab 6). |

## 7. Eksiklerin

Repoya ve paylaştığın konulara göre, önem sırasıyla:

| # | Konu | Neden | Nerede |
|---|---|---|---|
| 1 | HTTP ve sunucunun içi (thread, connection pool) | Circuit breaker'ın ve pool ayarının nedenini bunlar açıklar | Modül 1–2 |
| 2 | Transaction'ı doğru kullanmak: lost update, deadlock, retry | Slaytlar tanımı veriyor, asıl hatalar burada çıkar | Modül 4 |
| 3 | Kimlik doğrulama ve yetki (JWT, OAuth2) | API'miz şu an **herkese açık** | Modül 5–6 |
| 4 | Test (Testcontainers) | Elimizde yalnızca smoke testi var | Modül 7 |
| 5 | Gözlemlenebilirlik: metrik, log, tracing | İki servis + Kafka'da "istek nerede kayboldu?" sorusunun tek cevabı | Modül 10 |
| 6 | Cache (Redis) | Listende yok ama neredeyse her sistemde var | Modül 8 |
| 7 | CI/CD | Image'ı elle basmak canlıda kabul edilmez | Modül 11 |
| 8 | Saga, event şeması sürümleme, idempotency key | Mikroservislere geçince ilk karşılaşılanlar | Modül 9 |

**Ne zaman kullanmamalı?** Bu uygulama gerçek olsaydı tek Spring Boot + tek PostgreSQL yeterdi. Kafka, mikroservis ve OpenShift bir bedeldir. Yük, ekip sayısı ya da erişilebilirlik ihtiyacı gerektirince ödenir.

## ✅ Kontrol soruları

1. Kafka kapalıyken görev oluşturunca neden 201 döndü? Olay neredeydi?
2. `OutboxRelay` Kafka'ya gönderip satırı silemeden çökerse ne olur? Kullanıcı iki bildirim görür mü?
3. Circuit breaker'ı neden nginx'e değil uygulamanın içine koyduk?
4. HPA `maxReplicas: 50` olsaydı PostgreSQL'e ne olurdu? (İpucu: `max_connections` varsayılanı 100)
5. Aynı görevin "oluşturuldu" ve "tamamlandı" olayları neden ters sırada işlenmez?

## 🏠 Ödev
- [ ] Lab 2'deki index'i elle değil `V2__tasks_assignee_index.sql` migration'ıyla ekle. (Lab'da elle kurduysan önce `DROP INDEX tasks_assignee`.)
- [ ] `DELETE /tasks/{id}` ekle ve `TASK_DELETED` olayı üret. Önce sadece task-manager'ı güncelle, notification-service'in ne yaptığını DLT'de gör. Hangi servis önce deploy edilmeliydi?

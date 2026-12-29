# Önce "mvn package" ile jar üretilmiş olmalı.
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/*.jar app.jar
# root olarak çalışma. OpenShift zaten rastgele bir kullanıcı ID'si verir, jar'ı okuyabilmesi yeterli.
USER 1001
# Bellek sınırını container'ın limitinden hesapla.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-jar", "app.jar"]

package com.example.taskmanager;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

// Uygulamanın giriş noktası. Spring'e "buradan başla, bu paketi ve alt paketlerini tara" diyoruz.
@SpringBootApplication
@EnableScheduling // OutboxRelay'deki @Scheduled metodun çalışması için
public class TaskManagerApplication {

    public static void main(String[] args) {
        // Spring'i ayağa kaldırır: gömülü web sunucusunu (Tomcat) başlatır ve 8080 portunu dinlemeye başlar.
        SpringApplication.run(TaskManagerApplication.class, args);
    }
}

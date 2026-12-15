package com.example.campus_lost_and_found_backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication(scanBasePackages = "com.example.campus_lost_and_found_backend")
@EnableAsync
public class CampusLostAndFoundBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(CampusLostAndFoundBackendApplication.class, args);
    }
}

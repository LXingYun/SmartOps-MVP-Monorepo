package com.smartops;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "com.smartops")
@EnableScheduling
public class OperationsPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(OperationsPlatformApplication.class, args);
    }
}

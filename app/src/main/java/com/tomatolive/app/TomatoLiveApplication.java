package com.tomatolive.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "com.tomatolive")
public class TomatoLiveApplication {

    public static void main(String[] args) {
        SpringApplication.run(TomatoLiveApplication.class, args);
    }
}

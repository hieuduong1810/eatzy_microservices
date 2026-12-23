package com.eatzy.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.context.annotation.ComponentScan;

@org.springframework.scheduling.annotation.EnableScheduling
@SpringBootApplication
@EnableDiscoveryClient
@ComponentScan(basePackages = {"com.eatzy.auth", "com.eatzy.common"})
public class EatzyAuthServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(EatzyAuthServiceApplication.class, args);
    }
}

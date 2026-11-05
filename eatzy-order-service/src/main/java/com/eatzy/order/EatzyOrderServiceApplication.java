package com.eatzy.order;

import com.eatzy.common.config.FeignConfig;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableFeignClients(defaultConfiguration = FeignConfig.class)
@ComponentScan(basePackages = {"com.eatzy.order", "com.eatzy.common"})
public class EatzyOrderServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(EatzyOrderServiceApplication.class, args);
    }
}

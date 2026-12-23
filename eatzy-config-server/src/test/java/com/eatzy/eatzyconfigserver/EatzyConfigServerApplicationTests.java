package com.eatzy.eatzyconfigserver;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties={"eureka.client.enabled=false", "logging.config=classpath:logback-test.xml"})
class EatzyConfigServerApplicationTests {

    @Test
    void contextLoads() {
    }

}

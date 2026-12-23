package com.eatzy.common.security;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.eatzy.common.config.MetricsSecurityConfiguration;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.*;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@SpringJUnitWebConfig({MetricsSecurityConfiguration.class, MetricsSecurityTest.Config.class})
@TestPropertySource(properties = "EATZY_METRICS_TOKEN=synthetic-metrics-credential-for-http-tests-only")
class MetricsSecurityTest {
    static final String TOKEN = "synthetic-metrics-credential-for-http-tests-only";
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    MockMvc http;
    @BeforeEach void setup() { http = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build(); }

    @Test void correctCredentialCanOnlyReadMetricsAndDoesNotPersistAuthentication() throws Exception {
        http.perform(get("/actuator/prometheus").header(MetricsCredentials.HEADER, TOKEN)).andExpect(status().isOk());
        http.perform(get("/api/v1/orders").header(MetricsCredentials.HEADER, TOKEN)).andExpect(status().isUnauthorized());
        http.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());
        http.perform(post("/actuator/prometheus").header(MetricsCredentials.HEADER, TOKEN)).andExpect(status().isUnauthorized());
    }

    @Test void missingWrongAndDuplicateCredentialsAreRejected() throws Exception {
        http.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        http.perform(get("/actuator/prometheus").header(MetricsCredentials.HEADER, "wrong")).andExpect(status().isUnauthorized());
        http.perform(get("/actuator/prometheus").header(MetricsCredentials.HEADER, TOKEN, TOKEN)).andExpect(status().isUnauthorized());
        http.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test void unconfiguredOrWeakCredentialFailsClosed() {
        var environment = new org.springframework.mock.env.MockEnvironment();
        assertThat(MetricsCredentials.matches(environment, List.of(TOKEN))).isFalse();
        environment.setProperty("EATZY_METRICS_TOKEN", "short");
        assertThat(MetricsCredentials.matches(environment, List.of("short"))).isFalse();
    }

    @Configuration @EnableWebMvc @EnableWebSecurity static class Config {
        @Bean SecurityFilterChain application(HttpSecurity http) throws Exception {
            http.csrf(csrf -> csrf.disable()).formLogin(form -> form.disable()).httpBasic(basic -> basic.disable())
                    .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, error) -> response.sendError(401)))
                    .authorizeHttpRequests(auth -> auth.requestMatchers("/actuator/health").permitAll().anyRequest().authenticated());
            return http.build();
        }
        @Bean Endpoint endpoint() { return new Endpoint(); }
    }
    @RestController static class Endpoint { @RequestMapping("/**") String ok() { return "ok"; } }
}

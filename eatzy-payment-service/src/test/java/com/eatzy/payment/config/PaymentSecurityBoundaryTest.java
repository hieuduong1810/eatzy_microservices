package com.eatzy.payment.config;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitWebConfig({SecurityConfiguration.class,PaymentSecurityBoundaryTest.Config.class})
@TestPropertySource(properties={"app.jwks.uri=http://localhost/unused","EATZY_ORDER_SERVICE_TOKEN=synthetic-service-test-key-12345678901234567890"})
class PaymentSecurityBoundaryTest {
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy chain;
    @MockitoBean JwtDecoder decoder;
    MockMvc mvc;
    @BeforeEach void setup() {mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(chain).build();}
    @Test void anonymousCannotRefundOrMoveDriverMoney() throws Exception {
        for(String path:java.util.List.of("/api/v1/payment/refund","/api/v1/payment/cod/delivery","/api/v1/internal/payment/operations/key"))
            mvc.perform(post(path)).andExpect(status().isUnauthorized());
    }
    @Test void customerCannotUseInternalCommandsOrCreateMoney() throws Exception {
        when(decoder.decode("customer")).thenReturn(Jwt.withTokenValue("customer").header("alg","RS256")
                .subject("customer@example.test").claim("permission",java.util.List.of("ROLE_CUSTOMER")).build());
        for(String path:java.util.List.of("/api/v1/payment/refund","/api/v1/payment/initiate","/api/v1/wallet-transactions/deposit","/api/v1/internal/payment/operations/key"))
            mvc.perform(post(path).header("Authorization","Bearer customer")).andExpect(status().isForbidden());
    }
    @Test void validOrderServiceCanReachParticipant() throws Exception {
        mvc.perform(post("/api/v1/internal/payment/operations/key").header("X-Eatzy-Service","eatzy-order-service")
                .header("X-Eatzy-Service-Token","synthetic-service-test-key-12345678901234567890")).andExpect(status().isOk());
    }
    @Test void forgedServiceCredentialIsRejected() throws Exception {
        mvc.perform(post("/api/v1/internal/payment/operations/key").header("X-Eatzy-Service","eatzy-order-service")
                .header("X-Eatzy-Service-Token","forged")).andExpect(status().isUnauthorized());
    }
    @Test void sepayReachesItsWebhookWithoutAnAccountButNothingElse() throws Exception {
        mvc.perform(post("/api/v1/payment/sepay/webhook")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/payment/sepay/orders/10")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/payment/sepay/top-ups")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/payment/sepay/top-ups/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/payment/sepay/transfers")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/payment/sepay/transfers/1/resolve")).andExpect(status().isUnauthorized());
    }
    @Configuration @EnableWebSecurity @EnableWebMvc static class Config {@Bean Endpoint endpoint(){return new Endpoint();}}
    @RestController static class Endpoint {@PostMapping("/**") String command(){return "ok";}}
}

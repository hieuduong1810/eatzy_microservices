package com.eatzy.common.exception;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;
import com.eatzy.common.config.FormatRestResponse;
import feign.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.bind.annotation.*;

class FeignFailureAdviceTest {
    FeignException failure(int status, String path, String body) {
        var request = Request.create(Request.HttpMethod.POST,"http://dependent.test"+path,Map.of(),null,StandardCharsets.UTF_8,null);
        return FeignException.errorStatus("test",Response.builder().status(status).reason("Error").request(request).headers(Map.of()).body(body,StandardCharsets.UTF_8).build());
    }
    @RestController static class FailureController {
        final FeignException error;
        FailureController(FeignException error) { this.error=error; }
        @GetMapping("/fixture") Object fail() { throw error; }
    }
    @Test void cartBusinessValidationStays400WithSafeEnvelopeMessage() throws Exception {
        var error=failure(400,"/api/v1/restaurants/1/quote","{\"statusCode\":400,\"message\":\"Menu option is unavailable or belongs to another dish\"}");
        standaloneSetup(new FailureController(error)).setControllerAdvice(new FeignFailureAdvice(),new GlobalException(),new FormatRestResponse()).build()
                .perform(get("/fixture")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400))
                .andExpect(jsonPath("$.message").value("Menu option is unavailable or belongs to another dish"))
                .andExpect(jsonPath("$.data").isEmpty());
    }
    @ParameterizedTest @ValueSource(ints={401,403,500,502,503})
    void internalCredentialAndServerFailuresDoNotLogoutTheUserOrLeakBodies(int status) {
        var result=new FeignFailureAdvice().handle(failure(status,"/api/v1/internal/users/display","private upstream body"));
        assertThat(result.getStatusCode().value()).isEqualTo(503);
        assertThat(result.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(result.getBody().getMessage()).isEqualTo("A dependent service is temporarily unavailable");
    }
    @Test void externalOwnershipDenialRemains403() {
        var result=new FeignFailureAdvice().handle(failure(403,"/api/v1/orders/3","private"));
        assertThat(result.getStatusCode().value()).isEqualTo(403);
    }
    @Test void networkTimeoutIs504AndDoesNotExposeTheRequestOrExceptionMessage() {
        var request=Request.create(Request.HttpMethod.GET,"http://dependent.test/private",Map.of(),null,StandardCharsets.UTF_8,null);
        var error=new RetryableException(-1,"private request metadata",Request.HttpMethod.GET,
                new java.net.SocketTimeoutException("private transport metadata"),(Long)null,request);
        var result=new FeignFailureAdvice().handle(error);
        assertThat(result.getStatusCode().value()).isEqualTo(504);
        assertThat(result.getBody().getMessage()).isEqualTo("A dependent service timed out");
    }
    @ParameterizedTest @ValueSource(strings={"<html>stack and SQL</html>","{\"message\":\"no status\"}","{\"statusCode\":400,\"message\":\"line\\nSQL\"}"})
    void arbitraryBodiesAreNotForwarded(String body) {
        var result=new FeignFailureAdvice().handle(failure(400,"/quote",body));
        assertThat(result.getBody().getMessage()).isEqualTo("Request validation failed in a dependent service");
    }
    @Test void adviceIsAbsentWhenFeignIsNotOnTheGatewayClasspath() {
        new ApplicationContextRunner().withClassLoader(new FilteredClassLoader("feign"))
                .withUserConfiguration(FeignFailureAdvice.class).run(context -> assertThat(context).doesNotHaveBean(FeignFailureAdvice.class));
    }
}

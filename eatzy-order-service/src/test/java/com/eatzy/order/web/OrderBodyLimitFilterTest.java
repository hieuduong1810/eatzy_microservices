package com.eatzy.order.web;

import static org.assertj.core.api.Assertions.*;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

class OrderBodyLimitFilterTest {
    final OrderBodyLimitFilter filter = new OrderBodyLimitFilter();

    @Test
    void oversizedDeclaredLengthIsRejectedWithoutReadingOrCallingTheHandler() throws Exception {
        var request =
                new MockHttpServletRequest("POST", "/api/v1/orders") {
                    @Override
                    public long getContentLengthLong() {
                        return Long.MAX_VALUE;
                    }

                    @Override
                    public ServletInputStream getInputStream() {
                        throw new AssertionError("Must not read oversized body");
                    }
                };
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(chain.getRequest()).isNull();
        assertThat(response.getContentAsString())
                .contains("\"statusCode\":413", "\"error\":\"Payload too large\"");
    }

    @Test
    void unknownLengthCannotBypassTheStreamingLimit() throws Exception {
        var request =
                new MockHttpServletRequest("POST", "/api/v1/orders/delivery-fee") {
                    @Override
                    public long getContentLengthLong() {
                        return -1;
                    }
                };
        request.setContent(new byte[OrderBodyLimitFilter.MAX_BYTES + 1]);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void smallUtf8JsonReachesTheHandlerUnchanged() throws Exception {
        String body = "{\"vehicle_brand\":\"Xe mới\"}";
        var request = new MockHttpServletRequest("PUT", "/api/v1/orders");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        var called = new AtomicBoolean();
        filter.doFilter(
                request,
                new MockHttpServletResponse(),
                (req, res) -> {
                    var wrapped = (HttpServletRequest) req;
                    assertThat(wrapped.getContentLength())
                            .isEqualTo(body.getBytes(StandardCharsets.UTF_8).length);
                    assertThat(wrapped.getReader().readLine()).isEqualTo(body);
                    called.set(true);
                });
        assertThat(called).isTrue();
    }

    @Test
    void exactLimitIsAcceptedButUploadRoutesAreNotCappedByThisFilter() throws Exception {
        for (String path : new String[] {"/api/v1/orders/1/customer/cancel", "/api/v1/uploads"}) {
            var request = new MockHttpServletRequest("POST", path);
            int length =
                    path.endsWith("uploads")
                            ? OrderBodyLimitFilter.MAX_BYTES + 1
                            : OrderBodyLimitFilter.MAX_BYTES;
            request.setContent(new byte[length]);
            var called = new AtomicBoolean();
            filter.doFilter(
                    request,
                    new MockHttpServletResponse(),
                    (req, res) -> {
                        assertThat(req.getInputStream().readAllBytes()).hasSize(length);
                        called.set(true);
                    });
            assertThat(called).isTrue();
        }
    }
}

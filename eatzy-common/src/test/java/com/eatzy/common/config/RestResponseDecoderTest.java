package com.eatzy.common.config;

import feign.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class RestResponseDecoderTest {
    private final RestResponseDecoder decoder=new RestResponseDecoder(new ObjectMapper());
    Response response(byte[] bytes) {
        return Response.builder().status(200).reason("OK").request(Request.create(Request.HttpMethod.GET,"http://example.test",Map.of(),null,StandardCharsets.UTF_8,null))
                .headers(Map.of()).body(bytes).build();
    }
    @Test void unwrapsEnvelopeAndPreservesArraysPrimitivesAndNull() throws Exception {
        assertThat(decoder.decode(response("{\"statusCode\":200,\"data\":{\"id\":7}}".getBytes(StandardCharsets.UTF_8)),Map.class)).isEqualTo(Map.of("id",7));
        assertThat(decoder.decode(response("[1,2]".getBytes(StandardCharsets.UTF_8)),List.class)).isEqualTo(List.of(1,2));
        assertThat(decoder.decode(response("true".getBytes(StandardCharsets.UTF_8)),Boolean.class)).isEqualTo(true);
        assertThat(decoder.decode(response("{\"statusCode\":200,\"data\":null}".getBytes(StandardCharsets.UTF_8)),Map.class)).isNull();
    }
    @Test void rejectsOversizedDownstreamBodyBeforeParsing() {
        assertThatThrownBy(()->decoder.decode(response(new byte[4*1024*1024+1]),Map.class)).isInstanceOf(java.io.IOException.class).hasMessageContaining("limit");
    }
}

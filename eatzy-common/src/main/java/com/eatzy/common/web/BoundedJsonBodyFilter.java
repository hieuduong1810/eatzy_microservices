package com.eatzy.common.web;

import com.eatzy.common.dto.RestResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.web.filter.OncePerRequestFilter;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Bounded synchronous JSON command bodies; subclasses choose their route scope. */
public abstract class BoundedJsonBodyFilter extends OncePerRequestFilter {
    private final int maximumBytes;
    private final String rejectionMessage;
    private static final ObjectMapper JSON = new ObjectMapper();

    protected BoundedJsonBodyFilter(int maximumBytes, String rejectionMessage) {
        if (maximumBytes <= 0) throw new IllegalArgumentException("Positive body limit required");
        this.maximumBytes = maximumBytes;
        this.rejectionMessage = rejectionMessage;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getContentLengthLong() > maximumBytes) {
            reject(response);
            return;
        }
        byte[] body = request.getInputStream().readNBytes(maximumBytes + 1);
        if (body.length > maximumBytes) {
            reject(response);
            return;
        }
        chain.doFilter(
                new HttpServletRequestWrapper(request) {
                    @Override
                    public int getContentLength() {
                        return body.length;
                    }

                    @Override
                    public long getContentLengthLong() {
                        return body.length;
                    }

                    @Override
                    public ServletInputStream getInputStream() {
                        var input = new ByteArrayInputStream(body);
                        return new ServletInputStream() {
                            @Override
                            public int read() {
                                return input.read();
                            }

                            @Override
                            public int read(byte[] b, int off, int len) {
                                return input.read(b, off, len);
                            }

                            @Override
                            public boolean isFinished() {
                                return input.available() == 0;
                            }

                            @Override
                            public boolean isReady() {
                                return true;
                            }

                            @Override
                            public void setReadListener(ReadListener listener) {
                                if (listener == null)
                                    throw new IllegalArgumentException("ReadListener required");
                                try {
                                    if (!isFinished()) listener.onDataAvailable();
                                    if (isFinished()) listener.onAllDataRead();
                                } catch (IOException e) {
                                    listener.onError(e);
                                }
                            }
                        };
                    }

                    @Override
                    public BufferedReader getReader() {
                        return new BufferedReader(
                                new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
                    }
                },
                response);
    }

    private void reject(HttpServletResponse response) throws IOException {
        response.setStatus(413);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        var error = new RestResponse<Object>();
        error.setStatusCode(413);
        error.setError("Payload too large");
        error.setMessage(rejectionMessage);
        JSON.writeValue(response.getOutputStream(), error);
    }
}

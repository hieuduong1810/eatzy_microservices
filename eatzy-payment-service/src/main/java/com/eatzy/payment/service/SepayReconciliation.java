package com.eatzy.payment.service;

import com.eatzy.payment.config.SepayConfiguration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Asks SePay for the latest transfers, for those whose webhook never came through. */
@Slf4j
@Service
public class SepayReconciliation {
    private static final Duration LOOK_BACK = Duration.ofHours(24);
    private static final int MAX_PAGES = 10;
    private static final DateTimeFormatter FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private final SepayConfiguration config;
    private final BankTransferService transfers;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public SepayReconciliation(SepayConfiguration config, BankTransferService transfers, ObjectMapper json) {
        this.config = config;
        this.transfers = transfers;
        this.json = json;
    }

    @Scheduled(initialDelayString = "${sepay.reconcile-initial-delay-ms:60000}", fixedDelayString = "${sepay.reconcile-delay-ms:300000}")
    public void reconcile() {
        if (!config.canReconcile()) return;
        try {
            int found = 0;
            for (int page = 1; page <= MAX_PAGES; page++) {
                JsonNode answer = fetch(page);
                for (JsonNode row : answer.path("data")) if (book(row)) found++;
                if (!answer.path("meta").path("pagination").path("has_more").asBoolean(false)) break;
            }
            if (found > 0) log.warn("Reconciliation booked {} transfers that had no webhook", found);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            log.warn("SePay reconciliation deferred: {}", failure.getClass().getSimpleName());
        }
    }

    /** One that cannot be read must not keep back those after it. */
    private boolean book(JsonNode row) {
        try {
            SepayTransfer transfer = SepayTransfer.fromApi(row);
            return transfer != null && transfers.receive(transfer);
        } catch (RuntimeException failure) {
            log.warn("Transfer left for the next reconciliation: {}", failure.getClass().getSimpleName());
            return false;
        }
    }

    private JsonNode fetch(int page) throws Exception {
        String from = URLEncoder.encode(FORMAT.format(Instant.now().minus(LOOK_BACK)), StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.getApiUrl() + "?transfer_type=in&per_page=100&page=" + page
                        + "&transaction_date_sort=asc&transaction_date_from=" + from))
                .timeout(Duration.ofSeconds(15)).header("Authorization", "Bearer " + config.getApiToken()).GET().build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) throw new IllegalStateException("SePay answered " + response.statusCode());
        return json.readTree(response.body());
    }
}

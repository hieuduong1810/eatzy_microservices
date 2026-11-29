package com.eatzy.communication.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.*;
import org.springframework.kafka.support.KafkaHeaders;

/** One reviewed record, loopback broker only. Never resets offsets or commits a DLT consumer group. */
public final class DltReplayTool {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final Set<String> TOPICS = Set.of("order-events", "user-events", "restaurant-events",
            "order_events_topic", "cart_events_topic", "search_events_topic", "review_score_topic");

    public record Plan(String bootstrapServers, String topic, Integer partition, Long offset,
            boolean execute, String sourceSha256, String payloadSha256,
            String correctedPayloadFile, String correctedType) {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Provide one replay plan JSON path");
        Path file = Path.of(args[0]).toAbsolutePath().normalize();
        if (Files.size(file) > 65536) throw new IllegalArgumentException("Replay plan exceeds 64 KiB");
        Plan plan;
        try { plan = JSON.readValue(Files.readAllBytes(file), Plan.class); }
        catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new IllegalArgumentException("Invalid replay plan JSON; use the documented fields");
        }
        run(plan, file.getParent(), System.out);
    }

    public static void validate(Plan plan) {
        if (plan == null || plan.bootstrapServers() == null
                || !plan.bootstrapServers().matches("(127\\.0\\.0\\.1|localhost|\\[::1\\]):[0-9]{4,5}"))
            throw new IllegalArgumentException("Only one loopback Kafka broker is supported");
        int port = Integer.parseInt(plan.bootstrapServers().substring(plan.bootstrapServers().lastIndexOf(':') + 1));
        if (port < 1024 || port > 65535) throw new IllegalArgumentException("Invalid loopback port");
        if (plan.topic() == null || !plan.topic().endsWith(".DLT"))
            throw new IllegalArgumentException("Select a DLT topic");
        String target = plan.topic().substring(0, plan.topic().length() - 4);
        if (!TOPICS.contains(target) && !target.matches("audit-replay-[a-f0-9-]{36}"))
            throw new IllegalArgumentException("Topic is outside the replay allowlist");
        if (plan.partition() == null || plan.partition() < 0 || plan.offset() == null || plan.offset() < 0)
            throw new IllegalArgumentException("An exact partition and offset are required");
        if (plan.execute() && (!hash(plan.sourceSha256()) || !hash(plan.payloadSha256())))
            throw new IllegalArgumentException("Execution requires both SHA-256 values from the preview");
    }

    static void addTypeHeaders(Headers headers, String type) {
        headers.add("__TypeId__", type.getBytes(StandardCharsets.UTF_8));
        if (Set.of("java.util.Map", "java.util.HashMap", "java.util.LinkedHashMap").contains(type)) {
            // Spring's type mapper requires both nested type headers for a container type.
            headers.add("__KeyTypeId__", "java.lang.String".getBytes(StandardCharsets.UTF_8));
            headers.add("__ContentTypeId__", "java.lang.Object".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static boolean hash(String value) { return value != null && value.matches("[a-fA-F0-9]{64}"); }
    private static String digest(byte[] value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
    }
    static String sourceDigest(ConsumerRecord<byte[], byte[]> record) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        digestField(digest, record.key()); digestField(digest, record.value());
        for (var header : record.headers()) {
            digestField(digest, header.key().getBytes(StandardCharsets.UTF_8));
            digestField(digest, header.value());
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    private static void digestField(MessageDigest digest, byte[] field) {
        digest.update(ByteBuffer.allocate(4).putInt(field == null ? -1 : field.length).array());
        if (field != null) digest.update(field);
    }
    private static byte[] header(Headers headers, String name) {
        var values = headers.headers(name).iterator();
        if (!values.hasNext()) throw new IllegalArgumentException("Required replay header missing: " + name);
        byte[] value = values.next().value();
        if (value == null || values.hasNext()) throw new IllegalArgumentException("Ambiguous replay header: " + name);
        return value;
    }

    public static void run(Plan plan, Path directory, PrintStream output) throws Exception {
        validate(plan);
        String target = plan.topic().substring(0, plan.topic().length() - 4);
        var source = new TopicPartition(plan.topic(), plan.partition());
        var properties = new HashMap<String, Object>();
        properties.put("bootstrap.servers", plan.bootstrapServers());
        properties.put("enable.auto.commit", false);
        properties.put("isolation.level", "read_committed");
        properties.put("auto.offset.reset", "none");
        properties.put("max.poll.records", 1);
        properties.put("default.api.timeout.ms", 10000);
        properties.put("request.timeout.ms", 5000);
        ConsumerRecord<byte[], byte[]> record = null;
        try (var consumer = new KafkaConsumer<byte[], byte[]>(properties, new ByteArrayDeserializer(), new ByteArrayDeserializer())) {
            consumer.assign(List.of(source)); consumer.seek(source, plan.offset());
            for (int attempt = 0; attempt < 3 && record == null; attempt++) {
                for (var row : consumer.poll(Duration.ofSeconds(3))) {
                    if (row.offset() != plan.offset()) throw new IllegalArgumentException("Selected DLT offset is no longer available");
                    record = row;
                }
            }
        }
        if (record == null || record.value() == null || record.value().length > 1048576
                || (record.key() != null && record.key().length > 16384))
            throw new IllegalArgumentException("Selected DLT record is missing, a tombstone or oversized");
        String sourceHash = sourceDigest(record);
        byte[] payload = record.value();
        if (plan.correctedPayloadFile() != null) {
            Path base = directory.toRealPath();
            Path corrected = base.resolve(plan.correctedPayloadFile()).normalize().toRealPath();
            if (!corrected.startsWith(base) || !Files.isRegularFile(corrected) || Files.size(corrected) > 1048576)
                throw new IllegalArgumentException("Corrected JSON must be a bounded file inside the plan directory");
            payload = Files.readAllBytes(corrected);
        }
        String payloadHash = digest(payload);
        boolean hashesProvided = plan.sourceSha256() != null || plan.payloadSha256() != null;
        boolean hashesMatch = sourceHash.equalsIgnoreCase(plan.sourceSha256())
                && payloadHash.equalsIgnoreCase(plan.payloadSha256());
        var headers = new RecordHeaders();
        String invalid = null;
        String eventType = null;
        Integer targetPartition = null;
        try {
            byte[] eventId = header(record.headers(), "event-id");
            if (eventId.length > 150 || !new String(eventId, StandardCharsets.UTF_8).matches("[A-Za-z0-9:._-]{1,150}"))
                throw new IllegalArgumentException("A stable event-id is required; reconcile legacy records manually");
            if (!target.equals(new String(header(record.headers(), KafkaHeaders.DLT_ORIGINAL_TOPIC), StandardCharsets.UTF_8)))
                throw new IllegalArgumentException("Original topic does not match the allowed destination");
            byte[] partition = header(record.headers(), KafkaHeaders.DLT_ORIGINAL_PARTITION);
            if (partition.length != 4 || (targetPartition = ByteBuffer.wrap(partition).getInt()) < 0)
                throw new IllegalArgumentException("Invalid original partition");
            String type = plan.correctedType() == null
                    ? new String(header(record.headers(), "__TypeId__"), StandardCharsets.UTF_8) : plan.correctedType();
            eventType = type;
            if (!Set.of("java.util.Map", "java.util.LinkedHashMap", "java.util.HashMap").contains(type)
                    && !type.matches("com\\.eatzy\\.common\\.event\\.[A-Za-z0-9]+"))
                throw new IllegalArgumentException("Choose a trusted Eatzy event type or JSON map type");
            var tree = JSON.readTree(payload);
            if (tree == null || !tree.isObject()) throw new IllegalArgumentException("Replay payload must be a JSON object");
            JSON.treeToValue(tree, Class.forName(type));
            headers.add("event-id", eventId);
            addTypeHeaders(headers, type);
            headers.add("eatzy-replay-source", (plan.topic() + ":" + plan.partition() + ":" + plan.offset()).getBytes(StandardCharsets.UTF_8));
        } catch (Exception failure) {
            // Metadata only: parser exception messages may contain personal payload values.
            invalid = "Metadata/type/JSON validation failed; inspect the source securely and supply a correction";
        }
        var preview = new LinkedHashMap<String, Object>();
        preview.put("sourceTopic", plan.topic()); preview.put("sourcePartition", plan.partition()); preview.put("sourceOffset", plan.offset());
        preview.put("targetTopic", target); preview.put("targetPartition", targetPartition);
        preview.put("sourceSha256", sourceHash); preview.put("payloadSha256", payloadHash);
        preview.put("payloadBytes", payload.length);
        preview.put("hashesMatchPreview", hashesProvided ? hashesMatch : null);
        preview.put("validForReplay", invalid == null && (!hashesProvided || hashesMatch));
        // Only allowlisted type names are safe preview metadata.
        preview.put("eventType", invalid == null ? eventType : null);
        preview.put("execute", plan.execute());
        output.println(JSON.writeValueAsString(preview));
        if (!plan.execute()) return;
        if (invalid != null) throw new IllegalArgumentException(invalid);
        if (!hashesMatch)
            throw new IllegalArgumentException("Payload changed since preview; no record was published");
        var producerProperties = new HashMap<String, Object>();
        producerProperties.put("bootstrap.servers", plan.bootstrapServers());
        producerProperties.put("acks", "all"); producerProperties.put("enable.idempotence", true);
        producerProperties.put("max.block.ms", 5000); producerProperties.put("delivery.timeout.ms", 10000);
        producerProperties.put("request.timeout.ms", 5000);
        try (var producer = new KafkaProducer<byte[], byte[]>(producerProperties, new ByteArraySerializer(), new ByteArraySerializer())) {
            var sent = producer.send(new ProducerRecord<>(target, targetPartition, null, record.key(), payload, headers))
                    .get(12, java.util.concurrent.TimeUnit.SECONDS);
            output.println("Published one reviewed event to " + sent.topic() + ":" + sent.partition() + ":" + sent.offset()
                    + "; DLT consumer offsets were not changed");
        }
    }
}

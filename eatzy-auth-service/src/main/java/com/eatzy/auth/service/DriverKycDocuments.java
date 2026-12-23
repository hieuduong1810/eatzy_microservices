package com.eatzy.auth.service;

import com.eatzy.auth.domain.DriverProfile;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.beans.BeanWrapperImpl;

import java.time.LocalDate;
import java.util.*;

/** Explicit allowlist shared by compatibility PUT and versioned document endpoints. */
public final class DriverKycDocuments {
    private static final ObjectMapper JSON = new ObjectMapper();

    private record Field(String bean, String json, Class<?> type) {}

    private static final Map<String, Field> FIELDS;

    static {
        var fields = new LinkedHashMap<String, Field>();
        for (String name :
                List.of(
                        "vehicleDetails",
                        "nationalIdFront",
                        "nationalIdBack",
                        "nationalIdNumber",
                        "profilePhoto",
                        "driverLicenseImage",
                        "driverLicenseNumber",
                        "driverLicenseClass",
                        "driverLicenseExpiry",
                        "bankName",
                        "bankBranch",
                        "bankAccountHolder",
                        "bankAccountNumber",
                        "taxCode",
                        "bankAccountImage",
                        "vehicleType",
                        "vehicleBrand",
                        "vehicleModel",
                        "vehicleLicensePlate",
                        "vehicleYear",
                        "vehicleRegistrationImage",
                        "vehicleInsuranceImage",
                        "vehicleInsuranceExpiry",
                        "vehiclePhoto",
                        "criminalRecordImage",
                        "criminalRecordNumber",
                        "criminalRecordIssueDate")) {
            try {
                var f = DriverProfile.class.getDeclaredField(name);
                var annotation = f.getAnnotation(JsonProperty.class);
                String json = annotation == null ? name : annotation.value();
                fields.put(json, new Field(name, json, f.getType()));
            } catch (ReflectiveOperationException ex) {
                throw new ExceptionInInitializerError(ex);
            }
        }
        FIELDS = Collections.unmodifiableMap(fields);
    }

    private DriverKycDocuments() {}

    public static Set<String> jsonFields() {
        return FIELDS.keySet();
    }

    public static ObjectNode snapshot(DriverProfile profile) {
        var result = JSON.createObjectNode();
        var bean = new BeanWrapperImpl(profile);
        for (var f : FIELDS.values()) {
            Object value = bean.getPropertyValue(f.bean());
            if (value == null) result.putNull(f.json());
            else if (value instanceof Integer number) result.put(f.json(), number);
            else result.put(f.json(), value.toString());
        }
        return result;
    }

    static ObjectNode legacyChanges(DriverProfile active, DriverProfile requested) {
        var before = snapshot(active);
        var after = snapshot(requested);
        var changes = JSON.createObjectNode();
        for (String key : FIELDS.keySet())
            if (!after.path(key).isNull() && !after.get(key).equals(before.get(key)))
                changes.set(key, after.get(key));
        return changes;
    }

    static ObjectNode merge(ObjectNode base, JsonNode patch) {
        if (patch == null || !patch.isObject() || patch.isEmpty() || patch.size() > FIELDS.size())
            throw new IllegalArgumentException("A nonempty document patch is required");
        var result = base.deepCopy();
        patch.fields()
                .forEachRemaining(
                        e -> {
                            var f = FIELDS.get(e.getKey());
                            if (f == null)
                                throw new IllegalArgumentException("Unsupported KYC field");
                            value(f, e.getValue());
                            if (f.type() == Integer.class
                                    && !e.getValue().isNull()
                                    && (e.getValue().intValue() < 1000
                                            || e.getValue().intValue() > 9999))
                                throw new IllegalArgumentException("Invalid vehicle year");
                            result.set(e.getKey(), e.getValue().deepCopy());
                        });
        return result;
    }

    static void apply(DriverProfile profile, ObjectNode documents) {
        if (documents.size() != FIELDS.size())
            throw new IllegalArgumentException("Incomplete snapshot schema");
        var bean = new BeanWrapperImpl(profile);
        for (var f : FIELDS.values()) {
            if (!documents.has(f.json()))
                throw new IllegalArgumentException("Incomplete snapshot schema");
            bean.setPropertyValue(f.bean(), value(f, documents.get(f.json())));
        }
    }

    private static Object value(Field f, JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (f.type() == String.class) {
            if (!node.isTextual()
                    || node.textValue().codePointCount(0, node.textValue().length()) > 255)
                throw new IllegalArgumentException("KYC text exceeds storage limits");
            return node.textValue();
        }
        if (f.type() == Integer.class) {
            if (!node.isIntegralNumber() || !node.canConvertToInt())
                throw new IllegalArgumentException("Invalid vehicle year");
            return node.intValue();
        }
        if (f.type() == LocalDate.class) {
            if (!node.isTextual() || node.textValue().length() != 10)
                throw new IllegalArgumentException("Invalid KYC date");
            try {
                var date = LocalDate.parse(node.textValue());
                if (date.getYear() < 1000) throw new IllegalArgumentException("Invalid KYC date");
                return date;
            } catch (java.time.format.DateTimeParseException ex) {
                throw new IllegalArgumentException("Invalid KYC date");
            }
        }
        throw new IllegalStateException("Unsupported document schema");
    }

    static String encode(ObjectNode data) {
        try {
            return JSON.writeValueAsString(data);
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot serialize KYC snapshot");
        }
    }

    static ObjectNode decode(String data, int schema) {
        try {
            if (schema != 1) throw new IllegalArgumentException();
            JsonNode node = JSON.readTree(data);
            if (!(node instanceof ObjectNode object)) throw new IllegalArgumentException();
            apply(new DriverProfile(), object);
            return object;
        } catch (Exception ex) {
            // Do not retain parser exceptions containing identity/bank/document payload fragments.
            throw new IllegalStateException("Stored KYC snapshot is invalid");
        }
    }
}

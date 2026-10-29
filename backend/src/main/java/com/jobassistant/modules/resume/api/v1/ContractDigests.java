package com.jobassistant.modules.resume.api.v1;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** resume-json-v1: sorted object keys, ordered arrays, UTF-8, minimal plain decimal numbers. */
public final class ContractDigests {
    private static final ObjectMapper JSON = new ObjectMapper();
    private ContractDigests() {}

    public static String sha256(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical(JSON.valueToTree(value)).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }

    private static String canonical(JsonNode node) {
        if (node.isObject()) {
            var fields = new TreeMap<String, JsonNode>();
            node.properties().forEach(e -> fields.put(e.getKey(), e.getValue()));
            return "{" + String.join(",", fields.entrySet().stream()
                .map(e -> JSON.writeValueAsString(e.getKey()) + ":" + canonical(e.getValue())).toList()) + "}";
        }
        if (node.isArray()) {
            var items = new java.util.ArrayList<String>();
            node.forEach(item -> items.add(canonical(item)));
            return "[" + String.join(",", items) + "]";
        }
        if (node.isNumber()) return new BigDecimal(node.asText()).stripTrailingZeros().toPlainString();
        return JSON.writeValueAsString(node);
    }
}

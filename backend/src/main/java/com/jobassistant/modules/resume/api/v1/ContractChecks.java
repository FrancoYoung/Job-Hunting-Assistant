package com.jobassistant.modules.resume.api.v1;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.function.Function;

/** Structural checks only. These checks never establish authentication or factual truth. */
final class ContractChecks {
    private ContractChecks() {}

    static String text(String value, String field, int max) {
        if (value == null || value.codePoints().allMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp))
                || value.codePointCount(0, value.length()) > max) {
            throw new IllegalArgumentException(field + " must be nonblank and within its length limit");
        }
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            if ((Character.isISOControl(cp) && cp != '\n' && cp != '\t')
                    || (cp >= 0xD800 && cp <= 0xDFFF)
                    || Character.getType(cp) == Character.FORMAT) {
                throw new IllegalArgumentException(field + " contains unsupported control characters");
            }
            i += Character.charCount(cp);
        }
        return value;
    }

    static String optionalText(String value, String field, int max) {
        return value == null ? null : text(value, field, max);
    }

    static String id(String value, String field) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) {
            throw new IllegalArgumentException(field + " must be a stable identifier");
        }
        return value;
    }

    static String hash(String value, String field) {
        if (value == null || !value.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException(field + " must be a lowercase SHA-256 digest");
        }
        return value;
    }

    static <T> T required(T value, String field) {
        if (value == null) throw new IllegalArgumentException(field + " is required");
        return value;
    }

    static <T> List<T> list(List<T> values, String field, int min, int max) {
        if (values == null || values.size() < min || values.size() > max || values.stream().anyMatch(v -> v == null)) {
            throw new IllegalArgumentException(field + " has invalid size or null elements");
        }
        return List.copyOf(values);
    }

    static <T> void unique(List<T> values, Function<T, String> key, String field) {
        var ids = new HashSet<String>();
        for (T value : values) {
            if (!ids.add(key.apply(value))) throw new IllegalArgumentException(field + " contains duplicate identifiers");
        }
    }

    static double range(double value, double min, double max, String field) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(field + " is outside the supported range");
        }
        return value;
    }

    static String url(String value) {
        if (value == null) return null;
        if (value.length() > 2048 || !value.matches("[\\x21-\\x7E]+") || value.matches(".*[\\\\{}].*")) {
            throw new IllegalArgumentException("url contains unsupported characters");
        }
        final URI uri;
        try { uri = URI.create(value); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("url is invalid"); }
        boolean https = "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null
            && uri.getPort() <= 65535;
        boolean mailto = "mailto".equals(uri.getScheme()) && uri.isOpaque() && value.indexOf('?') < 0
            && uri.getRawSchemeSpecificPart().matches("[A-Za-z0-9.!#$%&'*+/=?^_`|~-]+@[A-Za-z0-9.-]+")
            && uri.getRawFragment() == null;
        if (!https && !mailto) throw new IllegalArgumentException("url must be HTTPS without userinfo or a plain mailto address");
        return value;
    }
}

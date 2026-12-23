package com.jobassistant.modules.jobs.integration;

import com.jobassistant.modules.jobs.service.JobsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import javax.net.ssl.SSLException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.channels.UnresolvedAddressException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

/** Only for the allowlisted public queries, including NetEase's read-only POST. */
final class CampusHttpClient {
    private static final Logger log = LoggerFactory.getLogger(CampusHttpClient.class);
    private static final Set<String> TRANSIENT_CODES = Set.of(
            "JOBS_SOURCE_CONNECT_TIMEOUT", "JOBS_SOURCE_TIMEOUT", "JOBS_SOURCE_DNS", "JOBS_SOURCE_UNAVAILABLE",
            "JOBS_SOURCE_HTTP_408", "JOBS_SOURCE_HTTP_429", "JOBS_SOURCE_HTTP_500",
            "JOBS_SOURCE_HTTP_502", "JOBS_SOURCE_HTTP_503", "JOBS_SOURCE_HTTP_504");
    private static final int MAX_ATTEMPTS = 3;
    private static final long MAX_WAIT_MS = 5_000;
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final Sleeper sleeper;

    interface Sleeper { void sleep(long millis) throws InterruptedException; }

    CampusHttpClient(ObjectMapper mapper) {
        this(mapper, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NEVER).build(), Thread::sleep);
    }

    CampusHttpClient(ObjectMapper mapper, HttpClient http, Sleeper sleeper) {
        this.mapper = mapper;
        this.http = http;
        this.sleeper = sleeper;
    }

    JsonNode request(String url, String body) {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12))
                .header("Accept", "application/json").header("User-Agent", "JobAssistant-PublicCampusCollector/1.0")
                .header("portal-type", "PC");
        if (body != null) builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        var request = builder.build();
        try {
            for (int attempt = 1; ; attempt++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                long wait = 400L << (attempt - 1);
                String code;
                try {
                    var response = http.send(request, ignored -> new LimitedBody());
                    int status = response.statusCode();
                    if (status == 200) {
                        var json = mapper.readTree(response.body());
                        if (json == null || json.isMissingNode()) throw failure("JOBS_SOURCE_INVALID_JSON");
                        return json;
                    }
                    code = "JOBS_SOURCE_HTTP_" + status;
                    if (!isTransient(code)) throw failure(code);
                    long retryAfter = response.headers().firstValue("Retry-After").map(CampusHttpClient::retryAfterMillis).orElse(0L);
                    // Never shorten a server-requested pause to fit the local retry budget.
                    if (retryAfter > MAX_WAIT_MS || (retryAfter > 0 && attempt == MAX_ATTEMPTS)) throw new Paused(code);
                    wait = Math.max(wait, retryAfter);
                } catch (JacksonException ex) {
                    throw failure("JOBS_SOURCE_INVALID_JSON");
                } catch (IOException ex) {
                    code = networkCode(ex);
                }
                if (attempt == MAX_ATTEMPTS) throw failure(code);
                log.warn("Campus query retry host={} path={} code={} attempt={} delayMs={}",
                        request.uri().getHost(), request.uri().getPath(), code, attempt, wait);
                sleeper.sleep(wait);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw failure("JOBS_COLLECTION_INTERRUPTED");
        }
    }

    private static String networkCode(IOException ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof JobsException jobs) throw jobs;
            if (cause instanceof HttpConnectTimeoutException) return "JOBS_SOURCE_CONNECT_TIMEOUT";
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) return "JOBS_SOURCE_TIMEOUT";
            if (cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) return "JOBS_SOURCE_DNS";
            if (cause instanceof SSLException) throw failure("JOBS_SOURCE_TLS");
        }
        return "JOBS_SOURCE_UNAVAILABLE";
    }

    private static long retryAfterMillis(String value) {
        try {
            var seconds = Long.parseLong(value);
            return seconds > MAX_WAIT_MS / 1000 ? MAX_WAIT_MS + 1 : Math.max(0, seconds) * 1000;
        } catch (NumberFormatException ignored) {
            try {
                var date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME);
                return Duration.between(Instant.now(), date.toInstant()).toMillis();
            } catch (DateTimeException invalidDate) {
                return 0;
            }
        }
    }

    static boolean isTransient(String code) { return TRANSIENT_CODES.contains(code); }

    static boolean stopSource(JobsException ex) {
        return ex instanceof Paused || switch (ex.code()) {
            case "JOBS_SOURCE_HTTP_401", "JOBS_SOURCE_HTTP_403", "JOBS_SOURCE_HTTP_429", "JOBS_SOURCE_TLS" -> true;
            default -> false;
        };
    }

    private static final class Paused extends JobsException {
        Paused(String code) { super(502, code, "官方来源要求暂停请求，请稍后重试"); }
    }

    static JobsException failure(String code) {
        return new JobsException(502, code, "官方来源暂不可用，请查看采集记录并稍后重试");
    }

    /** Keep the body bounded while receiving it, so the request timeout covers body completion too. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        public CompletionStage<byte[]> getBody() { return body; }
        public void onSubscribe(Flow.Subscription value) { subscription = value; value.request(1); }
        public void onNext(List<ByteBuffer> buffers) {
            for (var buffer : buffers) {
                if (buffer.remaining() > 2_000_000 - bytes.size()) { body.completeExceptionally(failure("JOBS_SOURCE_TOO_LARGE")); subscription.cancel(); return; }
                byte[] part = new byte[buffer.remaining()]; buffer.get(part); bytes.writeBytes(part);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) { body.completeExceptionally(error); }
        public void onComplete() { body.complete(bytes.toByteArray()); }
    }
}

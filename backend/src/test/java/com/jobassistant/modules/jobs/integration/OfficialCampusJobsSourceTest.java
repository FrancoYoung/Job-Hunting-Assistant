package com.jobassistant.modules.jobs.integration;

import com.jobassistant.modules.jobs.service.JobsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.net.UnknownHostException;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OfficialCampusJobsSourceTest {
    private final HttpClient http = mock(HttpClient.class);
    private final Queue<Object> responses = new ArrayDeque<>();
    private final List<HttpRequest> requests = new ArrayList<>();
    private final List<Long> delays = new ArrayList<>();
    private final OfficialCampusJobsSource source = source(delays::add);

    private OfficialCampusJobsSource source(CampusHttpClient.Sleeper sleeper) {
        return new OfficialCampusJobsSource(new CampusHttpClient(JsonMapper.builder().build(), http, sleeper));
    }

    @BeforeEach void setup() throws Exception {
        doAnswer(call -> {
            requests.add(call.getArgument(0));
            Object next = responses.remove();
            if (next instanceof Exception ex) throw ex;
            return next;
        }).when(http).send(any(HttpRequest.class), any());
    }

    @SuppressWarnings("unchecked")
    private void reply(int status, String body, String retryAfter) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        var headers = retryAfter.isEmpty() ? Map.<String, List<String>>of() : Map.of("Retry-After", List.of(retryAfter));
        when(response.headers()).thenReturn(HttpHeaders.of(headers, (key, value) -> true));
        responses.add(response);
    }

    private void json(String body) { reply(200, body, ""); }

    private void list(int pages, int... ids) {
        String rows = String.join(",", Arrays.stream(ids).mapToObj(id -> "{\"id\":" + id + ",\"job_type\":30}").toList());
        json("""
                {"code":200,"data":{"items":[%s],"_meta":{"page_count":%d}}}
                """.formatted(rows, pages));
    }

    private void detail(int id) {
        json("""
                {"code":"200","data":{"id":%d,"job_type":"30","name":"Java开发实习生",
                  "duty":"软件开发","requirement":"Java","work_city":[{"label":"深圳市"}]}}
                """.formatted(id));
    }

    @Test void retryConnectTimeoutAndRateLimitThenSucceedWithoutInflatingCounters() {
        responses.add(new HttpConnectTimeoutException("test"));
        reply(429, "", "2");
        list(1, 1, 1, 2);
        detail(1);
        detail(2);
        var result = source.fetch("TME_CAMPUS");
        assertThat(delays).containsExactly(400L, 2000L);
        assertThat(requests).extracting(req -> req.uri().getQuery())
                .containsExactly("page=1", "page=1", "page=1", "id=1", "id=2");
        assertThat(result.scanned()).isEqualTo(3);
        assertThat(result.vacancies()).extracting(CampusJobsSource.Vacancy::id).containsExactly("1", "2");
        assertThat(result.failedPages() + result.failedDetails()).isZero();
        assertThat(result.errorCode()).isEmpty();
    }

    @Test void exhaustedDetailTimeoutKeepsPreviousAndFollowingVacanciesAndNextPage() {
        list(2, 1, 2, 3);
        detail(1);
        for (int i = 0; i < 3; i++) responses.add(new HttpTimeoutException("test"));
        detail(3);
        list(2, 4);
        detail(4);
        var result = source.fetch("TME_CAMPUS");
        assertThat(delays).containsExactly(400L, 800L);
        assertThat(requests).extracting(req -> req.uri().getQuery())
                .containsExactly("page=1", "id=1", "id=2", "id=2", "id=2", "id=3", "page=2", "id=4");
        assertThat(result.vacancies()).extracting(CampusJobsSource.Vacancy::id).containsExactly("1", "3", "4");
        assertThat(result.scanned()).isEqualTo(4);
        assertThat(result.failedDetails()).isOne();
        assertThat(result.failedPages()).isZero();
        assertThat(result.errorCode()).isEqualTo("JOBS_SOURCE_TIMEOUT");
    }

    @Test void latePageFailureKeepsEarlierResultsAndCountsOnePageOnly() {
        list(3, 100);
        detail(100);
        for (int i = 0; i < 3; i++) reply(502, "", "");
        var result = source.fetch("TME_CAMPUS");
        assertThat(result.scanned()).isOne();
        assertThat(result.vacancies()).hasSize(1);
        assertThat(result.errorCode()).isEqualTo("JOBS_SOURCE_HTTP_502");
        assertThat(result.failedDetails()).isZero();
        assertThat(result.failedPages()).isOne();
        assertThat(result.bounded()).isFalse();
    }

    @Test void malformedAndMissingDetailsAreIsolatedWithoutRetryOrAcceptingWrongJob() {
        list(1, 1, 2, 3, 4, 5);
        json("<html>not JSON</html>");
        detail(999);
        reply(404, "", "");
        json("""
                {"code":200,"data":{"id":4,"job_type":40}}
                """);
        detail(5);
        var result = source.fetch("TME_CAMPUS");
        assertThat(delays).isEmpty();
        assertThat(result.errorCode()).isEqualTo("JOBS_SOURCE_INVALID_JSON");
        assertThat(result.failedDetails()).isEqualTo(3);
        assertThat(result.scanned()).isEqualTo(5);
        assertThat(result.vacancies()).extracting(CampusJobsSource.Vacancy::id).containsExactly("5");
    }

    @Test void longServerPauseEndsSourceWithoutRetryingOrContinuingToNextDetail() {
        list(1, 1, 2, 3);
        detail(1);
        reply(429, "", "90");
        var result = source.fetch("TME_CAMPUS");
        assertThat(delays).isEmpty();
        assertThat(requests).hasSize(3);
        assertThat(result.vacancies()).hasSize(1);
        assertThat(result.failedDetails()).isOne();
        assertThat(result.errorCode()).isEqualTo("JOBS_SOURCE_HTTP_429");
    }

    @Test void persistentOutageStopsAfterThreeExhaustedDetails() {
        list(1, 1, 2, 3, 4);
        for (int i = 0; i < 9; i++) responses.add(new IOException("connection reset"));
        var result = source.fetch("TME_CAMPUS");
        assertThat(requests).hasSize(10);
        assertThat(result.errorCode()).isEqualTo("JOBS_SOURCE_UNAVAILABLE");
        assertThat(result.failedDetails()).isEqualTo(3);
        assertThat(result.vacancies()).isEmpty();
    }

    @Test void firstPageNetworkFailuresAreClassifiedAndNonRetryableFailuresStopImmediately() {
        for (int i = 0; i < 3; i++) responses.add(new HttpConnectTimeoutException("test"));
        for (int i = 0; i < 3; i++) responses.add(new IOException(new UnknownHostException("test")));
        responses.add(new SSLHandshakeException("test"));
        responses.add(new IOException(CampusHttpClient.failure("JOBS_SOURCE_TOO_LARGE")));
        reply(403, "", "");
        json("{}");
        for (String code : List.of("CONNECT_TIMEOUT", "DNS", "TLS", "TOO_LARGE", "HTTP_403", "SCHEMA_CHANGED")) {
            var result = source.fetch("TME_CAMPUS");
            assertThat(result.failedPages()).isOne();
            assertThat(result.errorCode()).isEqualTo("JOBS_SOURCE_" + code);
            assertThat(result.vacancies()).isEmpty();
        }
        assertThat(delays).containsExactly(400L, 800L, 400L, 800L);
    }

    @Test void interruptionDuringBackoffIsPropagatedWithInterruptFlag() {
        list(1, 1, 2);
        reply(500, "", "");
        var interrupted = source(millis -> { throw new InterruptedException(); });
        try {
            assertThatThrownBy(() -> interrupted.fetch("TME_CAMPUS"))
                    .isInstanceOf(JobsException.class).extracting("code").isEqualTo("JOBS_COLLECTION_INTERRUPTED");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertThat(requests).hasSize(2);
        } finally {
            Thread.interrupted();
        }
    }

    @Test void failedDetailsAlsoCountTowardTheDetailLimit() {
        list(1, IntStream.rangeClosed(1, 161).toArray());
        reply(404, "", "");
        for (int id = 2; id <= 160; id++) detail(id);
        var result = source.fetch("TME_CAMPUS");
        assertThat(result.bounded()).isTrue();
        assertThat(result.failedDetails()).isOne();
        assertThat(result.vacancies()).hasSize(159);
        assertThat(requests).hasSize(161);
    }

    @Test void neteaseQueryCanRetryAndPreservesDataOnInvalidNextPage() {
        reply(503, "", "");
        json("""
                {"code":200,"data":{"pages":2,"list":[{"id":10,"workType":"1","workPlaceNameList":["杭州市"]}]}}
                """);
        json("""
                {"code":200,"data":{"pages":2}}
                """);
        var result = source.fetch("NETEASE_INTERNS");
        assertThat(requests).extracting(HttpRequest::method).containsExactly("POST", "POST", "POST");
        assertThat(result.vacancies()).hasSize(1);
        assertThat(result.errorCode()).isEqualTo("JOBS_SOURCE_SCHEMA_CHANGED");
        assertThat(result.failedPages()).isOne();
    }

    @Test void emptyLenovoListIsDistinctFromFailedDictionaryOrListRequest() {
        json("{}");
        var failure = source.fetch("LENOVO_CAMPUS");
        assertThat(failure.errorCode()).isEqualTo("JOBS_SOURCE_SCHEMA_CHANGED");
        assertThat(failure.failedPages()).isZero();
        json("""
                {"code":0,"result":[{"dictCode":"city_portal","children":[{"dictValue":"1","dictName":"北京"}]}]}
                """);
        json("""
                {"code":0,"result":{"total":0,"rows":[]}}
                """);
        var empty = source.fetch("LENOVO_CAMPUS");
        assertThat(empty.errorCode()).isEmpty();
        assertThat(empty.scanned()).isZero();
        assertThat(empty.vacancies()).isEmpty();
    }
}

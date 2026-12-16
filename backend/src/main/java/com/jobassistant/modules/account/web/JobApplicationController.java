package com.jobassistant.modules.account.web;

import com.jobassistant.modules.account.domain.JobApplication;
import com.jobassistant.modules.account.domain.JobApplication.Details;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.JobApplicationService;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/account/applications")
public class JobApplicationController {
    private static final Set<String> FIELDS = Set.of("company", "position", "stage", "note", "nextAt");
    private static final Set<String> STAGES = Set.of("PLANNED", "APPLIED", "INTERVIEW", "OFFER", "CLOSED");

    private final JobApplicationService applications;

    public JobApplicationController(JobApplicationService applications) {
        this.applications = applications;
    }

    @GetMapping
    public ApiResponse<List<JobApplication>> list() {
        return ApiResponse.ok(applications.list());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<JobApplication> create(@RequestBody JsonNode body) {
        Details details = details(body, "requestId");
        String requestId = body.path("requestId").asString("");
        if (!requestId.matches("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}")) {
            throw invalid("requestId", "请提供有效的添加请求标识。");
        }
        return ApiResponse.ok(applications.create(UUID.fromString(requestId).toString(), details));
    }

    @PutMapping("/{id}")
    public ApiResponse<JobApplication> update(@PathVariable String id, @RequestBody JsonNode body) {
        Details details = details(body, "expectedVersion");
        JsonNode version = body.path("expectedVersion");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.asLong() < 1) {
            throw invalidVersion();
        }
        return ApiResponse.ok(applications.update(id, version.asLong(), details));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Boolean>> delete(@PathVariable String id,
                                                   @RequestParam(required = false) String expectedVersion) {
        if (expectedVersion == null || !expectedVersion.matches("[1-9][0-9]{0,18}")) throw invalidVersion();
        long version;
        try {
            version = Long.parseLong(expectedVersion);
        } catch (NumberFormatException overflow) {
            throw invalidVersion();
        }
        applications.delete(id, version);
        return ApiResponse.ok(Map.of("deleted", true));
    }

    private static Details details(JsonNode body, String operationField) {
        if (!body.isObject() || body.propertyNames().stream()
            .anyMatch(key -> !FIELDS.contains(key) && !operationField.equals(key))) {
            throw invalid("body", "请求格式错误或包含不支持的字段。");
        }
        String company = label(body, "company", "公司");
        String position = label(body, "position", "岗位");
        String stage = body.path("stage").asString("");
        if (!STAGES.contains(stage)) throw invalid("stage", "请选择有效的投递阶段。");

        var note = body.path("note");
        if (!note.isString() || note.asString().codePoints().anyMatch(JobApplicationController::invalidNoteCharacter)
            || note.asString().codePointCount(0, note.asString().length()) > 1000) {
            throw invalid("note", "备注需为文本，最多 1000 字。");
        }
        return new Details(company, position, stage, nextAt(body.path("nextAt")), note.asString());
    }

    private static String label(JsonNode body, String key, String label) {
        var field = body.path(key);
        String text = field.isString() ? field.asString().strip() : "";
        if (text.isEmpty() || text.codePointCount(0, text.length()) > 100
            || text.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid(key, label + "不能为空，最多 100 字。");
        }
        return text;
    }

    private static boolean invalidNoteCharacter(int c) {
        return Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t';
    }

    private static Instant nextAt(JsonNode value) {
        if (value.isNull()) return null;
        if (value.isString() && value.asString().length() <= 40) {
            try {
                var when = OffsetDateTime.parse(value.asString());
                if (when.getYear() >= 1 && when.getYear() <= 9999) {
                    return when.toInstant().truncatedTo(ChronoUnit.MILLIS);
                }
            } catch (DateTimeParseException invalid) {
                // Show the same validation error for a missing offset and an invalid calendar date.
            }
        }
        throw invalid("nextAt", "请选择带时区的有效日期和时间，或清空日程。");
    }

    private static AccountException invalidVersion() {
        return invalid("expectedVersion", "请提供有效的投递记录版本。");
    }

    private static AccountException invalid(String field, String message) {
        return AccountException.invalidFields(Map.of(field, message));
    }
}

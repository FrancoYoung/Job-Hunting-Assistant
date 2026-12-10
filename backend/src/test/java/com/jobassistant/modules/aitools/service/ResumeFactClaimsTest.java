package com.jobassistant.modules.aitools.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ResumeFactClaimsTest {
    @Test
    void normalizesEquivalentYearMonthFormatsWithoutFalsePositives() {
        List<String> sources = List.of(
            "实习经历\n后端开发实习\n2026-06\n2026-08\n参与 Spring Boot 订单服务开发，延迟降低 30%。"
        );

        assertThat(ResumeFactClaims.unsupported("2026.06-2026.08 参与 Spring Boot 订单服务开发，延迟降低 30%。", sources))
            .isEmpty();
        assertThat(ResumeFactClaims.unsupported("2026年6月至2026年8月，参与订单服务开发。", sources))
            .isEmpty();
        assertThat(ResumeFactClaims.unsupported("2026/06 - 2026/08 参与订单服务开发。", sources))
            .isEmpty();
        assertThat(ResumeFactClaims.unsupported("2026.09 参与订单服务开发。", sources))
            .isNotEmpty();
    }
}

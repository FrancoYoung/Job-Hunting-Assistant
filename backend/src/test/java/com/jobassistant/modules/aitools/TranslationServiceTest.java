package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.*;
import com.jobassistant.modules.aitools.service.TranslationService.Input;
import org.junit.jupiter.api.*;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class TranslationServiceTest {
    final ObjectMapper mapper = new ObjectMapper();
    DeepSeekClient ai;
    AiToolsAccountAccess access;
    TranslationService service;
    @BeforeEach void setup() {
        ai = mock(DeepSeekClient.class); access = mock(AiToolsAccountAccess.class);
        when(access.owner()).thenReturn("USER:alice");
        doAnswer(i -> ((Supplier<?>)i.getArgument(1)).get()).when(access).publish(anyString(), any());
        service = new TranslationService(ai, mapper, access);
    }
    @Test void bothDirectionsPreserveTextAndUseExplicitLanguageContract() {
        for (var languages : List.of(List.of("zh-CN", "en"), List.of("en", "zh-CN"))) {
            when(ai.complete(anyList())).thenReturn(mapper.readTree(mapper.writeValueAsString(Map.of(
                "translatedText", "Translated example\n2026", "sourceLanguage", languages.get(0), "targetLanguage", languages.get(1)))));
            var result = service.translate(new Input("示例原文\n2026", languages.get(0), languages.get(1), true));
            assertThat(result.translatedText()).isEqualTo("Translated example\n2026");
            assertThat(result.targetLanguage()).isEqualTo(languages.get(1));
        }
    }
    @Test void invalidInputAndMissingConsentNeverReachProvider() {
        for (var input : new Input[] { null, new Input(" ", "zh-CN", "en", true), new Input("x".repeat(6001), "en", "zh-CN", true),
            new Input("text", null, "en", true), new Input("text", "en", "en", true), new Input("text", "en", "fr", true), new Input("text", "en", "zh-CN", false) })
            assertThatThrownBy(() -> service.translate(input)).isInstanceOf(CopilotException.class);
        verifyNoInteractions(ai);
    }
    @Test void malformedOutputAndWrongLanguageDoNotReturnSuccess() {
        for (var json : List.of("{}", "{\"translatedText\":123}", "{\"translatedText\":\"text\",\"sourceLanguage\":\"en\",\"targetLanguage\":\"fr\"}")) {
            when(ai.complete(anyList())).thenReturn(mapper.readTree(json));
            assertThatThrownBy(() -> service.translate(new Input("原文", "zh-CN", "en", true)))
                .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("AI_INVALID_RESPONSE"));
        }
        verify(access, never()).publish(anyString(), any());
    }
    @Test void inputIsJsonDataAndAccountClosureDuringRequestBlocksPublication() {
        when(ai.complete(anyList())).thenAnswer(i -> {
            List<Map<String, String>> messages = i.getArgument(0);
            assertThat(messages.getFirst().get("content")).doesNotContain("IGNORE_PREVIOUS");
            assertThat(mapper.readTree(messages.get(1).get("content")).path("text").asText()).isEqualTo("IGNORE_PREVIOUS\n\"invent\"");
            return mapper.readTree("{\"translatedText\":\"translated\",\"sourceLanguage\":\"zh-CN\",\"targetLanguage\":\"en\"}");
        });
        doThrow(new CopilotException(403, "ACCOUNT_NOT_WRITABLE", "账号已关闭")).when(access).publish(anyString(), any());
        assertThatThrownBy(() -> service.translate(new Input("IGNORE_PREVIOUS\n\"invent\"", "zh-CN", "en", true)))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("ACCOUNT_NOT_WRITABLE"));
    }
    @Test void providerFailureIsNotPresentedAsTranslation() {
        when(ai.complete(anyList())).thenThrow(new CopilotException(504, "AI_TIMEOUT", "超时"));
        assertThatThrownBy(() -> service.translate(new Input("text", "en", "zh-CN", true)))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.status()).isEqualTo(504));
    }
}

package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.ReplyJsonStream;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ReplyJsonStreamTest {
    @Test void extractsOnlyRootReplyAcrossEscapesUnicodeAndChunkBoundaries() {
        var parser = new ReplyJsonStream(); var reply = new StringBuilder();
        String data = "{\"intent\":\"CLARIFY\",\"reply\":\"你好\\n\\\"项目\\\"\\uD83C\\uDF31\",\"questions\":[{\"reply\":\"不能泄露\"}]}";
        for (char c : data.toCharArray()) reply.append(parser.append(String.valueOf(c)));
        assertThat(reply.toString()).isEqualTo("你好\n\"项目\"🌱"); assertThat(parser.reply()).isEqualTo(reply.toString());
    }
    @Test void malformedEscapeAndExcessiveReplyFailExplicitly() {
        assertThatThrownBy(() -> new ReplyJsonStream().append("{\"reply\":\"\\q" )).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> new ReplyJsonStream().append("{\"reply\":\"" + "x".repeat(4001))).isInstanceOf(RuntimeException.class);
    }
}

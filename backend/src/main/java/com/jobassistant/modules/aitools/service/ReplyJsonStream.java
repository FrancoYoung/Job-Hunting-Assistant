package com.jobassistant.modules.aitools.service;

/** Incremental extraction of the root JSON reply string; never leaks raw JSON or reasoning tokens. */
public final class ReplyJsonStream {
    private int depth, unicodeLeft, unicodeValue, sent;
    private boolean string, escape, key, expectingKey, replyValue, readingReply;
    private String currentKey = "";
    private final StringBuilder token = new StringBuilder(), reply = new StringBuilder();
    public String append(String text) {
        for (char c : text.toCharArray()) {
            if (string) {
                if (unicodeLeft > 0) {
                    int digit = Character.digit(c, 16); if (digit < 0) throw DeepSeekClient.invalid();
                    unicodeValue = unicodeValue * 16 + digit;
                    if (--unicodeLeft == 0) decoded((char)unicodeValue);
                } else if (escape) {
                    escape = false;
                    switch (c) {
                        case 'u' -> { unicodeLeft = 4; unicodeValue = 0; }
                        case 'n' -> decoded('\n'); case 'r' -> decoded('\r'); case 't' -> decoded('\t');
                        case 'b' -> decoded('\b'); case 'f' -> decoded('\f');
                        case '"', '\\', '/' -> decoded(c); default -> throw DeepSeekClient.invalid();
                    }
                } else if (c == '\\') escape = true;
                else if (c == '"') {
                    string = false;
                    if (key) { currentKey = token.toString(); expectingKey = false; }
                    readingReply = false; key = false;
                } else { if (c < 32) throw DeepSeekClient.invalid(); decoded(c); }
            } else if (c == '"') {
                string = true; token.setLength(0); key = depth == 1 && expectingKey;
                readingReply = depth == 1 && replyValue; replyValue = false;
            } else if (c == '{' || c == '[') { depth++; if (depth == 1 && c == '{') expectingKey = true; }
            else if (c == '}' || c == ']') depth--;
            else if (depth == 1 && c == ',') { expectingKey = true; replyValue = false; }
            else if (depth == 1 && c == ':') replyValue = "reply".equals(currentKey);
        }
        int end = reply.length(); if (end > sent && Character.isHighSurrogate(reply.charAt(end - 1))) end--;
        String delta = reply.substring(sent, end); sent = end; return delta;
    }
    private void decoded(char c) { if (key) token.append(c); if (readingReply) { reply.append(c); if (reply.length() > 4000) throw DeepSeekClient.invalid(); } }
    public String reply() { return reply.toString(); }
}

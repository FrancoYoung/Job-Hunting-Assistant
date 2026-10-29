package com.jobassistant.modules.resume.service.render;

/** Safe machine-readable failure. Never attach process output or a private source path. */
public final class RenderException extends RuntimeException {
    private final String code;
    public RenderException(String code) {
        super("Resume PDF rendering did not complete");
        this.code = code != null && code.matches("[A-Z][A-Z0-9_]{0,63}") ? code : "RENDERER_UNAVAILABLE";
    }
    public String code() { return code; }
}

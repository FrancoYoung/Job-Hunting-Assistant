package com.jobassistant.modules.resume.service.generation;

public interface GenerationModel {
    boolean configured();
    String generate(String systemPrompt, String inputJson);
}

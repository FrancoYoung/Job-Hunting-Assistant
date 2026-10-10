package com.jobassistant.shared.api;

import java.util.List;
public record ModuleStatus(String module, String owner, String state, List<String> capabilities) {}

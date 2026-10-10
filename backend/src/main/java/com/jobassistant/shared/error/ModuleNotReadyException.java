package com.jobassistant.shared.error;

public class ModuleNotReadyException extends RuntimeException {
    public ModuleNotReadyException(String module) { super(module + " business feature is not implemented yet"); }
}

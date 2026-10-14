package com.jobassistant.modules.account.continuation.service;

import com.jobassistant.modules.account.service.AccountException;
import org.springframework.http.HttpStatus;

/** Only a prebuilt safe HTTP view belongs in data, never an internal task record or participant exception. */
public class ContinuationHttpException extends AccountException {
    private final Object data;
    public ContinuationHttpException(HttpStatus status, String code, String message, Object data) {
        super(status, code, message); this.data = data;
    }
    public Object data() { return data; }
}

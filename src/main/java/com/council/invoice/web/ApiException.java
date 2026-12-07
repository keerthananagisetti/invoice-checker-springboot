package com.council.invoice.web;

import org.springframework.http.HttpStatus;

/** An error with a message meant for the clerk. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}

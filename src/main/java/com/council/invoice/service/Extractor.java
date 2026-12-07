package com.council.invoice.service;

import com.council.invoice.model.Invoice;

/** Turns an uploaded file into a structured invoice. */
public interface Extractor {
    Invoice extract(byte[] file, String mediaType, String filename);

    String name();

    default boolean isDemo() {
        return false;
    }
}

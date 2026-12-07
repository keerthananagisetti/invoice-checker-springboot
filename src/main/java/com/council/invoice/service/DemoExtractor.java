package com.council.invoice.service;

import com.council.invoice.model.Invoice;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;

/** Offline mode: returns the hand-checked extraction for the bundled sample invoices. */
public class DemoExtractor implements Extractor {
    private final ObjectMapper mapper;

    public DemoExtractor(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String name() {
        return "demo (no ANTHROPIC_API_KEY set)";
    }

    @Override
    public boolean isDemo() {
        return true;
    }

    @Override
    public Invoice extract(byte[] file, String mediaType, String filename) {
        String base = filename == null ? "" : filename.replaceAll("\\.[^.]+$", "");
        ClassPathResource res = new ClassPathResource("samples/demo/" + base + ".json");
        if (!base.matches("[A-Za-z0-9_\\-]+") || !res.exists()) {
            throw new UnsupportedDocumentException("Demo mode can only read the bundled sample invoices. "
                    + "Set ANTHROPIC_API_KEY to read any invoice.");
        }
        try (InputStream in = res.getInputStream()) {
            return mapper.readValue(in, Invoice.class);
        } catch (Exception e) {
            throw new RuntimeException("Could not read demo answer for " + base, e);
        }
    }

    /** Raised for a file demo mode can't handle (HTTP 422). */
    public static class UnsupportedDocumentException extends RuntimeException {
        public UnsupportedDocumentException(String msg) {
            super(msg);
        }
    }
}

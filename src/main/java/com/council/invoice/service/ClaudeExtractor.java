package com.council.invoice.service;

import com.council.invoice.model.Invoice;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.util.Base64;
import java.util.List;
import java.util.Map;

/** Reads an invoice with Claude, forcing the answer into a JSON tool schema. */
public class ClaudeExtractor implements Extractor {

    static final String PROMPT = """
            You are reading a supplier invoice for a UK city council accounts team.
            Record exactly what is printed on the document using the record_invoice tool. Rules:
            - Copy values; do NOT calculate or correct anything. If the printed total is wrong, record the printed total.
            - If a value is not on the document or you cannot read it, use null. Never guess.
            - Dates as YYYY-MM-DD. If a date is ambiguous (e.g. 03/04/2025), assume UK day/month order and mark confidence medium.
            - Numbers as plain numbers without currency symbols or thousands separators.
            - Set field_confidence low for anything smudged, handwritten, cut off, or inferred.
            - Put any concern in reader_notes (e.g. "total has been overwritten by hand").""";

    static final String SCHEMA = """
            {
              "type": "object",
              "properties": {
                "document_type": {"type": "string", "enum": ["invoice","credit_note","receipt","statement","quote","other"]},
                "vendor_name": {"type": ["string","null"]},
                "vendor_address": {"type": ["string","null"]},
                "vendor_vat_number": {"type": ["string","null"]},
                "invoice_number": {"type": ["string","null"]},
                "po_number": {"type": ["string","null"], "description": "Council purchase order number if shown"},
                "invoice_date": {"type": ["string","null"], "description": "YYYY-MM-DD"},
                "due_date": {"type": ["string","null"], "description": "YYYY-MM-DD; null if only payment terms are given"},
                "payment_terms": {"type": ["string","null"]},
                "currency": {"type": ["string","null"], "description": "ISO code e.g. GBP"},
                "line_items": {"type": "array", "items": {"type": "object", "properties": {
                    "description": {"type": ["string","null"]},
                    "quantity": {"type": ["number","null"]},
                    "unit_price": {"type": ["number","null"]},
                    "line_total": {"type": ["number","null"]}},
                  "required": ["description","quantity","unit_price","line_total"]}},
                "subtotal": {"type": ["number","null"]},
                "tax_rate_percent": {"type": ["number","null"]},
                "tax_amount": {"type": ["number","null"]},
                "total": {"type": ["number","null"], "description": "Amount payable as printed"},
                "bank_sort_code": {"type": ["string","null"]},
                "bank_account_number": {"type": ["string","null"]},
                "field_confidence": {"type": "object", "description": "For each field above you filled: high | medium | low",
                  "additionalProperties": {"type": "string", "enum": ["high","medium","low"]}},
                "reader_notes": {"type": "array", "items": {"type": "string"},
                  "description": "Anything a clerk should know: illegible parts, handwriting, stamps, corrections, multiple invoices in one file"}
              },
              "required": ["document_type","vendor_name","invoice_number","invoice_date","total","line_items","field_confidence","reader_notes"]
            }""";

    private final RestClient http;
    private final ObjectMapper mapper;
    private final String model;

    public ClaudeExtractor(RestClient.Builder builder, ObjectMapper mapper, String apiKey, String model) {
        this.mapper = mapper;
        this.model = model;
        this.http = builder
                .baseUrl("https://api.anthropic.com")
                .defaultHeader("x-api-key", apiKey)
                .defaultHeader("anthropic-version", "2023-06-01")
                .build();
    }

    @Override
    public String name() {
        return "claude:" + model;
    }

    @Override
    public Invoice extract(byte[] file, String mediaType, String filename) {
        try {
            Map<String, Object> fileBlock = Map.of(
                    "type", mediaType.equals("application/pdf") ? "document" : "image",
                    "source", Map.of("type", "base64", "media_type", mediaType,
                            "data", Base64.getEncoder().encodeToString(file)));
            Map<String, Object> body = Map.of(
                    "model", model,
                    "max_tokens", 4096,
                    "tools", List.of(Map.of(
                            "name", "record_invoice",
                            "description", "Record the fields read from the invoice.",
                            "input_schema", mapper.readTree(SCHEMA))),
                    "tool_choice", Map.of("type", "tool", "name", "record_invoice"),
                    "messages", List.of(Map.of("role", "user", "content", List.of(
                            fileBlock, Map.of("type", "text", "text", PROMPT)))));

            JsonNode res = http.post()
                    .uri("/v1/messages")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);

            if (res != null) {
                for (JsonNode block : res.path("content")) {
                    if ("tool_use".equals(block.path("type").asText())) {
                        return mapper.treeToValue(block.path("input"), Invoice.class);
                    }
                }
            }
            throw new IllegalStateException("AI response contained no structured result");
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("AI service call failed: " + e.getMessage(), e);
        }
    }
}

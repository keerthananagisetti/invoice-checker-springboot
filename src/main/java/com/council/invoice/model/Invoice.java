package com.council.invoice.model;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.util.List;
import java.util.Map;

/**
 * What the AI read from one document. Every field may be null: the AI is told never to guess.
 * JSON uses snake_case (vendor_name, invoice_number, ...) to match the AI tool schema and the UI.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record Invoice(
        String documentType,
        String vendorName,
        String vendorAddress,
        String vendorVatNumber,
        String invoiceNumber,
        String poNumber,
        String invoiceDate,
        String dueDate,
        String paymentTerms,
        String currency,
        List<LineItem> lineItems,
        Double subtotal,
        Double taxRatePercent,
        Double taxAmount,
        Double total,
        String bankSortCode,
        String bankAccountNumber,
        Map<String, String> fieldConfidence,
        List<String> readerNotes) {

    public List<LineItem> lineItemsOrEmpty() {
        return lineItems == null ? List.of() : lineItems;
    }

    public Map<String, String> fieldConfidenceOrEmpty() {
        return fieldConfidence == null ? Map.of() : fieldConfidence;
    }

    public List<String> readerNotesOrEmpty() {
        return readerNotes == null ? List.of() : readerNotes;
    }
}

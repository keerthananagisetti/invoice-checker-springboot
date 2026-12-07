package com.council.invoice.model;

import java.util.List;
import java.util.Map;

/** Small request/response types for the REST API. */
public final class Dtos {
    private Dtos() {
    }

    public enum Severity { BLOCK, REVIEW, INFO }

    public enum Status { READY, NEEDS_REVIEW, BLOCKED }

    /** One finding. field is the invoice field it concerns, e.g. "total" or "line_items[0]". */
    public record Issue(Severity severity, String field, String message) {
    }

    public record CheckResult(Status status, List<Issue> issues) {
    }

    public record ExtractResponse(Invoice invoice, CheckResult checks, Map<String, Object> meta) {
    }

    public record ApproveRequest(Invoice invoice, String clerk, String note) {
    }

    public record ErrorResponse(String error) {
    }
}

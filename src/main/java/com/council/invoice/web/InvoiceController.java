package com.council.invoice.web;

import com.council.invoice.model.ApprovedInvoice;
import com.council.invoice.model.Dtos.ApproveRequest;
import com.council.invoice.model.Dtos.CheckResult;
import com.council.invoice.model.Dtos.ExtractResponse;
import com.council.invoice.model.Dtos.Status;
import com.council.invoice.model.Invoice;
import com.council.invoice.repo.ApprovedInvoiceRepository;
import com.council.invoice.service.Extractor;
import com.council.invoice.service.ValidationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.hibernate.exception.ConstraintViolationException;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 *   GET  /api/info        mode (demo or real AI) and settings
 *   POST /api/extract     raw file body; Content-Type pdf/png/jpeg; X-Filename header
 *   POST /api/revalidate  edited invoice JSON; re-runs the checks after a clerk correction
 *   POST /api/approve     {invoice, clerk, note}; refuses BLOCKED invoices (409)
 *   GET  /api/approved    approved list (the duplicate ledger)
 */
@RestController
@RequestMapping("/api")
public class InvoiceController {
    static final List<String> ALLOWED = List.of("application/pdf", "image/png", "image/jpeg", "image/webp", "image/gif");

    private final Extractor extractor;
    private final ValidationService validator;
    private final ApprovedInvoiceRepository repo;
    private final Clock clock;
    private final long maxBytes;

    public InvoiceController(Extractor extractor, ValidationService validator, ApprovedInvoiceRepository repo, Clock clock,
                             @Value("${invoice.max-upload-bytes:15728640}") long maxBytes) {
        this.extractor = extractor;
        this.validator = validator;
        this.repo = repo;
        this.clock = clock;
        this.maxBytes = maxBytes;
    }

    @GetMapping("/info")
    public Map<String, Object> info() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("extractor", extractor.name());
        m.put("demo", extractor.isDemo());
        m.put("high_value_threshold", validator.highValueThreshold());
        return m;
    }

    @PostMapping("/extract")
    public ExtractResponse extract(@RequestBody(required = false) byte[] body,
                                   @RequestHeader(value = "Content-Type", required = false) String contentType,
                                   @RequestHeader(value = "X-Filename", required = false) String filename) {
        String type = contentType == null ? "" : contentType.split(";")[0].trim().toLowerCase();
        String name = filename == null ? "upload" : URLDecoder.decode(filename, StandardCharsets.UTF_8);
        if (!ALLOWED.contains(type)) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Please upload a PDF, PNG or JPEG (got " + type + ").");
        }
        if (body == null || body.length == 0) throw new ApiException(HttpStatus.BAD_REQUEST, "Empty file.");
        if (body.length > maxBytes) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "File is larger than 15 MB.");

        long t0 = System.currentTimeMillis();
        Invoice inv = extractor.extract(body, type, name);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("filename", name);
        meta.put("extractor", extractor.name());
        meta.put("seconds", (System.currentTimeMillis() - t0) / 1000.0);
        return new ExtractResponse(inv, validator.check(inv, repo.findAll()), meta);
    }

    @PostMapping("/revalidate")
    public ExtractResponse revalidate(@RequestBody Invoice inv) {
        return new ExtractResponse(inv, validator.check(inv, repo.findAll()), null);
    }

    @PostMapping("/approve")
    public ApprovedInvoice approve(@RequestBody ApproveRequest req) {
        if (req == null || req.invoice() == null) throw new ApiException(HttpStatus.BAD_REQUEST, "No invoice supplied.");
        String clerk = trimToNull(req.clerk());
        String note = trimToNull(req.note());
        if (clerk == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Enter your name or staff ID before approving.");

        // Re-check on the server: never trust the browser's verdict.
        CheckResult checks = validator.check(req.invoice(), repo.findAll());
        if (checks.status() == Status.BLOCKED) {
            String duplicate = duplicateMessage(checks);
            throw new ApiException(HttpStatus.CONFLICT,
                    duplicate == null
                            ? "This invoice has blocking problems and cannot be approved here. Escalate it."
                            : duplicate);
        }
        if (checks.status() == Status.NEEDS_REVIEW && note == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "This invoice had warnings. Add a short note saying what you checked.");
        }
        try {
            return repo.save(ApprovedInvoice.from(req.invoice(), checks.status().name(), clerk, note, Instant.now(clock)));
        } catch (DataIntegrityViolationException e) {
            if (!isIdentityConflict(e)) throw e;
            String duplicate = duplicateMessage(validator.check(req.invoice(), repo.findAll()));
            if (duplicate == null) throw e;
            throw new ApiException(HttpStatus.CONFLICT, duplicate);
        }
    }

    @GetMapping("/approved")
    public List<ApprovedInvoice> approved() {
        return repo.findAllByOrderByApprovedAtDesc();
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String duplicateMessage(CheckResult checks) {
        return checks.issues().stream()
                .map(issue -> issue.message())
                .filter(message -> message.startsWith("DUPLICATE:"))
                .findFirst()
                .orElse(null);
    }

    private static boolean isIdentityConflict(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                if (name != null) {
                    String normalizedName = name.toLowerCase(java.util.Locale.ROOT).replace("\"", "");
                    int schemaSeparator = normalizedName.lastIndexOf('.');
                    if (schemaSeparator >= 0) normalizedName = normalizedName.substring(schemaSeparator + 1);
                    if (normalizedName.equals("uq_approved_invoice_normalized_identity")
                            || normalizedName.startsWith("uq_approved_invoice_normalized_identity_index")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}

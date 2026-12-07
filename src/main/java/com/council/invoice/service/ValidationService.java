package com.council.invoice.service;

import com.council.invoice.model.ApprovedInvoice;
import com.council.invoice.model.Dtos.CheckResult;
import com.council.invoice.model.Dtos.Issue;
import com.council.invoice.model.Dtos.Severity;
import com.council.invoice.model.Dtos.Status;
import com.council.invoice.model.Invoice;
import com.council.invoice.model.LineItem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.council.invoice.model.Dtos.Severity.BLOCK;
import static com.council.invoice.model.Dtos.Severity.INFO;
import static com.council.invoice.model.Dtos.Severity.REVIEW;

/**
 * Deterministic checks run on the AI's output. The AI reads; this code decides.
 * Nothing here trusts the model: every number is re-added and every rule is plain code.
 *
 * BLOCK  - must not be paid as-is (missing essentials, totals don't add up, duplicate, not an invoice).
 * REVIEW - a person must look before approving.
 * INFO   - context only.
 */
@Service
public class ValidationService {

    /** Pennies of rounding tolerated between printed and recomputed amounts. */
    static final double TOLERANCE = 0.02;
    static final Set<Double> UK_VAT_RATES = Set.of(0.0, 5.0, 20.0);
    static final Set<String> MONEY_FIELDS = Set.of("total", "subtotal", "tax_amount", "invoice_number",
            "vendor_name", "bank_sort_code", "bank_account_number");

    private final double highValueThreshold;
    private final Clock clock;

    public ValidationService(@Value("${invoice.high-value-threshold:10000}") double highValueThreshold, Clock clock) {
        this.highValueThreshold = highValueThreshold;
        this.clock = clock;
    }

    public double highValueThreshold() {
        return highValueThreshold;
    }

    public CheckResult check(Invoice inv, List<ApprovedInvoice> approved) {
        List<Issue> issues = new ArrayList<>();
        LocalDate today = LocalDate.now(clock);

        // 1. Is it an invoice at all?
        if (inv.documentType() != null && !inv.documentType().equals("invoice")) {
            issues.add(new Issue(BLOCK, "document_type", "This looks like a " + inv.documentType().replace('_', ' ')
                    + ", not an invoice. Do not pay from it."));
        }

        // 2. Essentials present.
        requirePresent(issues, "vendor_name", inv.vendorName());
        requirePresent(issues, "invoice_number", inv.invoiceNumber());
        requirePresent(issues, "invoice_date", inv.invoiceDate());
        if (inv.total() == null) issues.add(new Issue(BLOCK, "total", "Total could not be found on the document."));

        // 3. Arithmetic.
        Double subtotal = inv.subtotal(), tax = inv.taxAmount(), total = inv.total(), rate = inv.taxRatePercent();
        List<LineItem> lines = inv.lineItemsOrEmpty();
        if (lines.isEmpty()) {
            issues.add(new Issue(REVIEW, "line_items", "No line items were found, so the total can't be cross-checked."));
        }
        double lineSum = 0;
        boolean lineSumComplete = !lines.isEmpty();
        for (int i = 0; i < lines.size(); i++) {
            LineItem li = lines.get(i);
            if (li == null || li.lineTotal() == null) { lineSumComplete = false; continue; }
            lineSum += li.lineTotal();
            if (li.quantity() != null && li.unitPrice() != null && !near(li.quantity() * li.unitPrice(), li.lineTotal())) {
                issues.add(new Issue(REVIEW, "line_items[" + i + "]", "Line " + (i + 1) + ": " + fmt(li.quantity()) + " x "
                        + money(li.unitPrice()) + " = " + money(li.quantity() * li.unitPrice())
                        + ", but the invoice says " + money(li.lineTotal()) + "."));
            }
        }
        if (lineSumComplete && subtotal != null && !near(lineSum, subtotal)) {
            issues.add(new Issue(REVIEW, "subtotal", "Line items add up to " + money(lineSum)
                    + " but the subtotal printed is " + money(subtotal) + "."));
        }
        if (subtotal != null && tax != null && total != null && !near(subtotal + tax, total)) {
            issues.add(new Issue(BLOCK, "total", "Subtotal " + money(subtotal) + " + VAT " + money(tax) + " = "
                    + money(subtotal + tax) + ", but the total printed is " + money(total) + "."));
        } else if (subtotal == null && tax == null && lineSumComplete && total != null && !near(lineSum, total)) {
            issues.add(new Issue(BLOCK, "total", "Line items add up to " + money(lineSum)
                    + " but the total printed is " + money(total) + "."));
        } else if (total != null && (subtotal == null || tax == null)) {
            issues.add(new Issue(REVIEW, "total", "Subtotal or VAT is missing, so the total could not be fully checked."));
        }
        if (rate != null && !UK_VAT_RATES.contains(rate)) {
            issues.add(new Issue(REVIEW, "tax_rate_percent", "VAT rate " + fmt(rate) + "% is not a standard UK rate (0, 5, 20)."));
        }
        if (rate != null && subtotal != null && tax != null && !near(subtotal * rate / 100.0, tax, 0.05)) {
            issues.add(new Issue(REVIEW, "tax_amount", fmt(rate) + "% of " + money(subtotal) + " is "
                    + money(subtotal * rate / 100.0) + ", but VAT printed is " + money(tax) + "."));
        }
        if (tax != null && tax > 0 && blank(inv.vendorVatNumber())) {
            issues.add(new Issue(REVIEW, "vendor_vat_number", "VAT is charged but no supplier VAT number was found."));
        }
        if (total != null && total < 0) {
            issues.add(new Issue(REVIEW, "total", "The total is negative. This may be a credit note."));
        }
        if (total != null && total >= highValueThreshold) {
            issues.add(new Issue(REVIEW, "total", "High-value invoice (" + money(total)
                    + "). Needs a second check under the council's limit of " + money(highValueThreshold) + "."));
        }

        // 4. Currency.
        if (!blank(inv.currency()) && !inv.currency().equalsIgnoreCase("GBP")) {
            issues.add(new Issue(REVIEW, "currency", "Invoice is in " + inv.currency() + ", not GBP."));
        }

        // 5. Dates.
        LocalDate invDate = date(issues, "invoice_date", inv.invoiceDate());
        LocalDate due = date(issues, "due_date", inv.dueDate());
        if (invDate != null) {
            if (invDate.isAfter(today)) issues.add(new Issue(REVIEW, "invoice_date", "Invoice date is in the future."));
            if (ChronoUnit.DAYS.between(invDate, today) > 365) {
                issues.add(new Issue(REVIEW, "invoice_date", "Invoice is more than a year old."));
            }
        }
        if (invDate != null && due != null && due.isBefore(invDate)) {
            issues.add(new Issue(REVIEW, "due_date", "Due date is before the invoice date."));
        }
        if (blank(inv.poNumber())) {
            issues.add(new Issue(INFO, "po_number", "No purchase order number on the invoice."));
        }

        // 6. The AI's own doubts.
        for (Map.Entry<String, String> e : inv.fieldConfidenceOrEmpty().entrySet()) {
            if ("low".equals(e.getValue())) {
                issues.add(new Issue(REVIEW, e.getKey(), label(e.getKey()) + " was hard to read. Check it against the document."));
            } else if ("medium".equals(e.getValue()) && MONEY_FIELDS.contains(e.getKey())) {
                issues.add(new Issue(REVIEW, e.getKey(), label(e.getKey())
                        + " was not read with full confidence. Check it against the document."));
            }
        }
        for (String note : inv.readerNotesOrEmpty()) {
            if (!blank(note)) issues.add(new Issue(REVIEW, "reader_notes", "AI note: " + note));
        }

        // 7. Duplicates and changed bank details, against previously approved invoices.
        String vendor = Normalizer.vendor(inv.vendorName());
        String number = Normalizer.invoiceNumber(inv.invoiceNumber());
        String sort = Normalizer.digits(inv.bankSortCode());
        String acct = Normalizer.digits(inv.bankAccountNumber());
        if (approved != null && !vendor.isEmpty()) {
            for (ApprovedInvoice prev : approved) {
                if (!vendor.equals(Normalizer.vendor(prev.getVendorName()))) continue;
                String prevNo = Normalizer.invoiceNumber(prev.getInvoiceNumber());
                if (!number.isEmpty() && number.equals(prevNo)) {
                    issues.add(new Issue(BLOCK, "invoice_number", "DUPLICATE: invoice " + prev.getInvoiceNumber()
                            + " from this supplier was already approved on " + prev.getApprovedAt() + "."));
                } else if (total != null && prev.getTotal() != null && near(total, prev.getTotal())) {
                    LocalDate prevDate = parse(prev.getInvoiceDate());
                    if (invDate != null && prevDate != null && Math.abs(ChronoUnit.DAYS.between(prevDate, invDate)) <= 31) {
                        issues.add(new Issue(REVIEW, "total", "Possible duplicate: same supplier and same amount ("
                                + money(total) + ") as invoice " + prev.getInvoiceNumber() + " dated " + prevDate + "."));
                    }
                }
                String prevSort = Normalizer.digits(prev.getBankSortCode());
                String prevAcct = Normalizer.digits(prev.getBankAccountNumber());
                if (!acct.isEmpty() && !prevAcct.isEmpty() && (!acct.equals(prevAcct) || !sort.equals(prevSort))) {
                    issues.add(new Issue(REVIEW, "bank_account_number", "Bank details differ from the last approved invoice "
                            + "from this supplier. Confirm by phone using a number already on file (a common fraud)."));
                }
            }
        }

        List<Issue> unique = new ArrayList<>(new LinkedHashSet<>(issues));
        Status status = Status.READY;
        for (Issue i : unique) {
            if (i.severity() == BLOCK) { status = Status.BLOCKED; break; }
            if (i.severity() == REVIEW) status = Status.NEEDS_REVIEW;
        }
        return new CheckResult(status, unique);
    }

    // ---- helpers ----
    private static void requirePresent(List<Issue> issues, String field, String value) {
        if (blank(value)) issues.add(new Issue(BLOCK, field, label(field) + " could not be found on the document."));
    }

    private static LocalDate date(List<Issue> issues, String field, String value) {
        if (blank(value)) return null;
        LocalDate d = parse(value);
        if (d == null) issues.add(new Issue(REVIEW, field, label(field) + " '" + value + "' is not a valid date."));
        return d;
    }

    static LocalDate parse(String s) {
        if (s == null) return null;
        try {
            return LocalDate.parse(s.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static boolean near(double a, double b) {
        return near(a, b, TOLERANCE);
    }

    static boolean near(double a, double b, double tol) {
        return Math.abs(a - b) <= tol + 1e-9;
    }

    static String money(double d) {
        return String.format(Locale.UK, "£%,.2f", d);
    }

    static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    static String label(String f) {
        String s = Objects.requireNonNullElse(f, "").replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}

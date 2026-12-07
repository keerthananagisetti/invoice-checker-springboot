package com.council.invoice;

import com.council.invoice.model.ApprovedInvoice;
import com.council.invoice.model.Dtos.CheckResult;
import com.council.invoice.model.Dtos.Status;
import com.council.invoice.model.Invoice;
import com.council.invoice.service.Normalizer;
import com.council.invoice.service.ValidationService;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rules layer, no Spring context. Uses the hand-checked extractions in samples/demo/
 * so the decision for every test invoice is pinned down.
 */
class ValidationServiceTest {
    static final ObjectMapper M = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    static final Clock TODAY = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneId.of("Europe/London"));
    final ValidationService v = new ValidationService(10000, TODAY);
    final List<ApprovedInvoice> none = List.of();

    // ---- each sample on its own ----
    @Test void cleanInvoiceIsReady() throws Exception {
        assertThat(v.check(load("01_clean_stationery"), none).status()).isEqualTo(Status.READY);
    }

    @Test void faintScanNeedsReview() throws Exception {
        assertThat(v.check(load("02_scanned_grounds_maintenance"), none).status()).isEqualTo(Status.NEEDS_REVIEW);
    }

    @Test void wrongPrintedTotalIsBlockedWithBothFigures() throws Exception {
        CheckResult r = v.check(load("03_arithmetic_error"), none);
        assertThat(r.status()).isEqualTo(Status.BLOCKED);
        assertThat(messages(r)).anyMatch(m -> m.contains("£690.00") && m.contains("£700.00"));
    }

    @Test void handwrittenTotalIsBlockedAndFlagged() throws Exception {
        CheckResult r = v.check(load("05_handwritten_amendment"), none);
        assertThat(r.status()).isEqualTo(Status.BLOCKED);
        assertThat(messages(r)).anyMatch(m -> m.contains("hard to read"));
    }

    @Test void creditNoteIsBlocked() throws Exception {
        assertThat(v.check(load("06_credit_note"), none).status()).isEqualTo(Status.BLOCKED);
    }

    @Test void highValueNeedsReview() throws Exception {
        CheckResult r = v.check(load("07_bank_details_changed"), none);
        assertThat(r.status()).isEqualTo(Status.NEEDS_REVIEW);
        assertThat(messages(r)).anyMatch(m -> m.contains("High-value"));
    }

    @Test void phonePhotoNeedsReviewForUncertainBankDetails() throws Exception {
        CheckResult r = v.check(load("08_phone_photo"), none);
        assertThat(r.status()).isEqualTo(Status.NEEDS_REVIEW);
        assertThat(messages(r)).anyMatch(m -> m.startsWith("Bank account number was not read with full confidence"));
    }

    @Test void multiPageInvoiceAddsUpAcrossPages() throws Exception {
        Invoice inv = load("09_multi_page");
        assertThat(inv.lineItems()).hasSize(8);   // 6 lines on page 1 + 2 on page 2
        assertThat(v.check(inv, none).status()).isEqualTo(Status.READY);
    }

    @Test void foreignCurrencyAndVatRateNeedReview() throws Exception {
        CheckResult r = v.check(load("10_foreign_currency"), none);
        assertThat(r.status()).isEqualTo(Status.NEEDS_REVIEW);
        assertThat(messages(r)).anyMatch(m -> m.contains("in EUR, not GBP"));
        assertThat(messages(r)).anyMatch(m -> m.contains("23%"));
    }

    @Test void missingInvoiceNumberAndDateBlock() throws Exception {
        CheckResult r = v.check(load("11_missing_details"), none);
        assertThat(r.status()).isEqualTo(Status.BLOCKED);
        assertThat(messages(r)).anyMatch(m -> m.startsWith("Invoice number could not be found"));
        assertThat(messages(r)).anyMatch(m -> m.startsWith("Invoice date could not be found"));
    }

    // ---- against approved history ----
    @Test void resentCopyIsBlockedAsDuplicate() throws Exception {
        List<ApprovedInvoice> ledger = List.of(approved(load("01_clean_stationery")));
        CheckResult r = v.check(load("04_duplicate_of_01"), ledger);
        assertThat(r.status()).isEqualTo(Status.BLOCKED);
        assertThat(messages(r)).anyMatch(m -> m.contains("DUPLICATE"));
    }

    @Test void changedBankDetailsFlagged() throws Exception {
        List<ApprovedInvoice> ledger = List.of(approved(load("02_scanned_grounds_maintenance")));
        assertThat(messages(v.check(load("07_bank_details_changed"), ledger))).anyMatch(m -> m.contains("Bank details differ"));
    }

    @Test void sameAmountWithinAMonthIsPossibleDuplicate() throws Exception {
        List<ApprovedInvoice> ledger = List.of(approved(load("01_clean_stationery")));
        Invoice inv = edit("01_clean_stationery", n -> n.put("invoice_number", "INV-10477").put("invoice_date", "2026-11-20"));
        assertThat(messages(v.check(inv, ledger))).anyMatch(m -> m.contains("Possible duplicate"));
    }

    // ---- individual rules ----
    @Test void missingInvoiceNumberBlocks() throws Exception {
        Invoice inv = edit("01_clean_stationery", n -> n.putNull("invoice_number"));
        assertThat(v.check(inv, none).status()).isEqualTo(Status.BLOCKED);
    }

    @Test void lineMismatchesFlagged() throws Exception {
        Invoice inv = edit("01_clean_stationery", n -> ((ObjectNode) n.get("line_items").get(0)).put("line_total", 95.0));
        List<String> m = messages(v.check(inv, none));
        assertThat(m).anyMatch(s -> s.startsWith("Line 1"));
        assertThat(m).anyMatch(s -> s.contains("Line items add up to £255.00"));
    }

    @Test void dateProblemsFlagged() throws Exception {
        Invoice inv = edit("01_clean_stationery", n -> n.put("invoice_date", "2027-01-10").put("due_date", "2026-12-01"));
        List<String> m = messages(v.check(inv, none));
        assertThat(m).anyMatch(s -> s.contains("in the future"));
        assertThat(m).anyMatch(s -> s.contains("Due date is before"));
        Invoice bad = edit("01_clean_stationery", n -> n.put("invoice_date", "31/02/2026"));
        assertThat(messages(v.check(bad, none))).anyMatch(s -> s.contains("not a valid date"));
    }

    @Test void currencyAndVatRateFlagged() throws Exception {
        assertThat(messages(v.check(edit("01_clean_stationery", n -> n.put("currency", "EUR")), none)))
                .anyMatch(s -> s.contains("not GBP"));
        assertThat(messages(v.check(edit("01_clean_stationery", n -> n.put("tax_rate_percent", 17.5)), none)))
                .anyMatch(s -> s.contains("17.5%"));
    }

    @Test void onePennyRoundingTolerated() throws Exception {
        assertThat(v.check(edit("01_clean_stationery", n -> n.put("total", 300.01)), none).status()).isEqualTo(Status.READY);
    }

    @Test void normalisation() {
        assertThat(Normalizer.vendor("OFFICE SUPPLIES LIMITED")).isEqualTo(Normalizer.vendor("Office Supplies Ltd."));
        assertThat(Normalizer.invoiceNumber("INV 010421")).isEqualTo(Normalizer.invoiceNumber("inv-10421"));
        assertThat(Normalizer.invoiceNumber("10421")).isNotEqualTo(Normalizer.invoiceNumber("10422"));
    }

    // ---- helpers ----
    static ObjectNode tree(String name) throws Exception {
        try (InputStream in = new ClassPathResource("samples/demo/" + name + ".json").getInputStream()) {
            return (ObjectNode) M.readTree(in);
        }
    }

    static Invoice load(String name) throws Exception {
        return M.treeToValue(tree(name), Invoice.class);
    }

    static Invoice edit(String name, Consumer<ObjectNode> change) throws Exception {
        ObjectNode n = tree(name);
        change.accept(n);
        return M.treeToValue(n, Invoice.class);
    }

    static ApprovedInvoice approved(Invoice inv) {
        return ApprovedInvoice.from(inv, "READY", "test", null, Instant.parse("2026-11-10T10:00:00Z"));
    }

    static List<String> messages(CheckResult r) {
        List<String> out = new ArrayList<>();
        r.issues().forEach(i -> out.add(i.message()));
        return out;
    }
}

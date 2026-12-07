package com.council.invoice.service;

import com.council.invoice.model.ApprovedInvoice;
import com.council.invoice.repo.ApprovedInvoiceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Backfills normalized identity columns before the application starts accepting approvals. */
@Component
@DependsOn("entityManagerFactory")
public class ApprovedInvoiceIdentityMigration implements InitializingBean {
    private static final Logger log = LoggerFactory.getLogger(ApprovedInvoiceIdentityMigration.class);

    private final ApprovedInvoiceRepository repository;
    private final JdbcTemplate jdbc;

    public ApprovedInvoiceIdentityMigration(ApprovedInvoiceRepository repository, JdbcTemplate jdbc) {
        this.repository = repository;
        this.jdbc = jdbc;
    }

    @Override
    public void afterPropertiesSet() {
        List<ApprovedInvoice> existing = repository.findAll();
        Map<Identity, List<Long>> idsByIdentity = new LinkedHashMap<>();
        for (ApprovedInvoice invoice : existing) {
            invoice.normalizeIdentity();
            String vendor = invoice.getNormalizedVendorName();
            String number = invoice.getNormalizedInvoiceNumber();
            if (!vendor.isEmpty() && !number.isEmpty()) {
                idsByIdentity.computeIfAbsent(new Identity(vendor, number), ignored -> new ArrayList<>())
                        .add(invoice.getId());
            }
        }

        List<String> duplicates = idsByIdentity.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .map(entry -> "IDs " + entry.getValue() + " for supplier '" + entry.getKey().vendor()
                        + "', invoice '" + entry.getKey().invoiceNumber() + "'")
                .toList();
        if (!duplicates.isEmpty()) {
            String details = String.join("; ", duplicates);
            log.error("Cannot migrate approved invoice identities: {}", details);
            throw new IllegalStateException("Existing approved invoices contain duplicate normalized identities: "
                    + details + ". Back up the database, reconcile these records while preserving the audit history, "
                    + "then restart to apply the uniqueness constraint.");
        }

        if (!existing.isEmpty()) {
            repository.saveAllAndFlush(existing);
            log.info("Backfilled normalized identities for {} approved invoices.", existing.size());
        }
        jdbc.execute("ALTER TABLE approved_invoice ALTER COLUMN normalized_vendor_name SET NOT NULL");
        jdbc.execute("ALTER TABLE approved_invoice ALTER COLUMN normalized_invoice_number SET NOT NULL");
    }

    private record Identity(String vendor, String invoiceNumber) {
    }
}

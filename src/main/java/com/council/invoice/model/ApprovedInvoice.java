package com.council.invoice.model;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.council.invoice.service.Normalizer;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/** An invoice a clerk approved. The history used to catch duplicates and bank-detail changes. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(
        name = "uq_approved_invoice_normalized_identity",
        columnNames = {"normalized_vendor_name", "normalized_invoice_number"}))
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ApprovedInvoice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String vendorName;
    private String invoiceNumber;
    @Column(name = "normalized_vendor_name")
    private String normalizedVendorName;
    @Column(name = "normalized_invoice_number")
    private String normalizedInvoiceNumber;
    private String invoiceDate;
    private Double total;
    private String currency;
    private String bankSortCode;
    private String bankAccountNumber;
    private String statusAtApproval;
    private String clerk;
    @Column(length = 2000)
    private String note;
    private Instant approvedAt;

    protected ApprovedInvoice() {
    }

    public static ApprovedInvoice from(Invoice inv, String status, String clerk, String note, Instant at) {
        ApprovedInvoice a = new ApprovedInvoice();
        a.vendorName = inv.vendorName();
        a.invoiceNumber = inv.invoiceNumber();
        a.normalizeIdentity();
        a.invoiceDate = inv.invoiceDate();
        a.total = inv.total();
        a.currency = inv.currency();
        a.bankSortCode = inv.bankSortCode();
        a.bankAccountNumber = inv.bankAccountNumber();
        a.statusAtApproval = status;
        a.clerk = clerk;
        a.note = note;
        a.approvedAt = at;
        return a;
    }

    public Long getId() { return id; }
    public String getVendorName() { return vendorName; }
    public String getInvoiceNumber() { return invoiceNumber; }
    @JsonIgnore
    public String getNormalizedVendorName() { return normalizedVendorName; }
    @JsonIgnore
    public String getNormalizedInvoiceNumber() { return normalizedInvoiceNumber; }
    public String getInvoiceDate() { return invoiceDate; }
    public Double getTotal() { return total; }
    public String getCurrency() { return currency; }
    public String getBankSortCode() { return bankSortCode; }
    public String getBankAccountNumber() { return bankAccountNumber; }
    public String getStatusAtApproval() { return statusAtApproval; }
    public String getClerk() { return clerk; }
    public String getNote() { return note; }
    public Instant getApprovedAt() { return approvedAt; }

    @PrePersist
    @PreUpdate
    public void normalizeIdentity() {
        normalizedVendorName = Normalizer.vendor(vendorName);
        normalizedInvoiceNumber = Normalizer.invoiceNumber(invoiceNumber);
    }
}

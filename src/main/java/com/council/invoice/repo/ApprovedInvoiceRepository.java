package com.council.invoice.repo;

import com.council.invoice.model.ApprovedInvoice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ApprovedInvoiceRepository extends JpaRepository<ApprovedInvoice, Long> {
    List<ApprovedInvoice> findAllByOrderByApprovedAtDesc();
}

package com.factory.orderaudit.invoice;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CreditNoteRepository extends JpaRepository<CreditNote, Long> {
    long countByInvoiceId(Long invoiceId);

    List<CreditNote> findByInvoiceIdOrderByCreditDateDescIdDesc(Long invoiceId);
}

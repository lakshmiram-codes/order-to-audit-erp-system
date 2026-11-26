package com.factory.orderaudit.invoice;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CreditNoteRepository extends JpaRepository<CreditNote, Long> {
    long countByInvoiceId(Long invoiceId);
}

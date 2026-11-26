package com.factory.orderaudit.invoice;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface DispatchRepository extends JpaRepository<Dispatch, Long> {
    boolean existsByInvoiceId(Long invoiceId);
    Optional<Dispatch> findByInvoiceId(Long invoiceId);
}

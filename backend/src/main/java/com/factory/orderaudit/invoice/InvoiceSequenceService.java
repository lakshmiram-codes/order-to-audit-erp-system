package com.factory.orderaudit.invoice;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InvoiceSequenceService {

    private final EntityManager entityManager;

    /**
     * Atomically allocates the next sequential invoice number for a financial year
     * using PostgreSQL row-level UPSERT locking on invoice_sequences.
     */
    @Transactional
    public long nextSequence(String financialYear) {
        Object result = entityManager.createNativeQuery("""
                INSERT INTO invoice_sequences (financial_year, next_number)
                VALUES (:fy, 1)
                ON CONFLICT (financial_year)
                DO UPDATE SET next_number = invoice_sequences.next_number + 1
                RETURNING next_number
                """)
                .setParameter("fy", financialYear)
                .getSingleResult();
        return ((Number) result).longValue();
    }
}

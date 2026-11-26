package com.factory.orderaudit.inventory;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface StockLedgerRepository extends JpaRepository<StockLedger, Long> {

    @Query("""
            SELECT sl FROM StockLedger sl
            JOIN FETCH sl.inventoryItem ii
            LEFT JOIN FETCH sl.createdBy u
            WHERE sl.transactionDate >= :fromDate
              AND sl.transactionDate <= :toDate
            ORDER BY sl.transactionDate DESC, sl.id DESC
            """)
    Page<StockLedger> findBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate, Pageable pageable);

    @Query("""
            SELECT sl FROM StockLedger sl
            JOIN FETCH sl.inventoryItem ii
            LEFT JOIN FETCH sl.createdBy u
            WHERE ii.id = :itemId
              AND sl.transactionDate >= :fromDate
              AND sl.transactionDate <= :toDate
            ORDER BY sl.transactionDate DESC, sl.id DESC
            """)
    Page<StockLedger> findByItemBetweenDates(@Param("itemId") Long itemId, @Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate, Pageable pageable);

    @Query("""
            SELECT sl FROM StockLedger sl
            JOIN FETCH sl.inventoryItem ii
            LEFT JOIN FETCH sl.createdBy u
            WHERE ii.itemType = :itemType
              AND sl.transactionDate >= :fromDate
              AND sl.transactionDate <= :toDate
            ORDER BY sl.transactionDate DESC, sl.id DESC
            """)
    Page<StockLedger> findByTypeBetweenDates(@Param("itemType") InventoryItemType itemType, @Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate, Pageable pageable);

    default Page<StockLedger> searchLedger(
            Long itemId,
            InventoryItemType itemType,
            LocalDate fromDate,
            LocalDate toDate,
            Pageable pageable
    ) {
        LocalDate from = fromDate != null ? fromDate : LocalDate.of(1900, 1, 1);
        LocalDate to = toDate != null ? toDate : LocalDate.of(2999, 12, 31);
        if (itemId != null) {
            return findByItemBetweenDates(itemId, from, to, pageable);
        }
        if (itemType != null) {
            return findByTypeBetweenDates(itemType, from, to, pageable);
        }
        return findBetweenDates(from, to, pageable);
    }

    @Query("""
            SELECT sl FROM StockLedger sl
            JOIN FETCH sl.inventoryItem ii
            WHERE sl.transactionDate >= :fromDate
              AND sl.transactionDate <= :toDate
            ORDER BY sl.transactionDate ASC, sl.id ASC
            """)
    List<StockLedger> findAllBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    default List<StockLedger> findAllForReport(InventoryItemType itemType, LocalDate fromDate, LocalDate toDate) {
        LocalDate from = fromDate != null ? fromDate : LocalDate.of(1900, 1, 1);
        LocalDate to = toDate != null ? toDate : LocalDate.of(2999, 12, 31);
        List<StockLedger> list = findAllBetweenDates(from, to);
        if (itemType == null) return list;
        return list.stream().filter(sl -> sl.getInventoryItem().getItemType() == itemType).toList();
    }

    boolean existsByInventoryItemId(Long inventoryItemId);

    boolean existsByInventoryItemIdAndTransactionType(Long inventoryItemId, StockTransactionType transactionType);

    boolean existsBySourceDocTypeAndSourceDocIdAndTransactionType(
            String sourceDocType, Long sourceDocId, StockTransactionType transactionType);

    List<StockLedger> findByInventoryItemIdOrderByTransactionDateAscIdAsc(Long inventoryItemId);

    List<StockLedger> findTop50ByInventoryItemIdOrderByTransactionDateDescIdDesc(Long inventoryItemId);

    @Query("""
            SELECT sl FROM StockLedger sl
            JOIN FETCH sl.inventoryItem ii
            LEFT JOIN FETCH sl.createdBy u
            WHERE sl.sourceDocType = :sourceDocType
              AND sl.sourceDocId = :sourceDocId
            ORDER BY sl.id ASC
            """)
    List<StockLedger> findBySourceDocOrderByIdAsc(
            @Param("sourceDocType") String sourceDocType,
            @Param("sourceDocId") Long sourceDocId
    );
}

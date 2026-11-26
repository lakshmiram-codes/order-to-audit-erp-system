package com.factory.orderaudit.inventory;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface StockBalanceRepository extends JpaRepository<StockBalance, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT sb FROM StockBalance sb JOIN FETCH sb.inventoryItem WHERE sb.inventoryItemId = :itemId")
    Optional<StockBalance> findWithLockByInventoryItemId(@Param("itemId") Long itemId);

    @Query("""
            SELECT sb FROM StockBalance sb
            JOIN FETCH sb.inventoryItem ii
            WHERE (LOWER(ii.name) LIKE LOWER(CONCAT('%', :search, '%'))
                   OR LOWER(ii.code) LIKE LOWER(CONCAT('%', :search, '%')))
            ORDER BY ii.itemType ASC, ii.name ASC
            """)
    List<StockBalance> searchAll(@Param("search") String search);

    @Query("""
            SELECT sb FROM StockBalance sb
            JOIN FETCH sb.inventoryItem ii
            WHERE ii.itemType = :itemType
              AND (LOWER(ii.name) LIKE LOWER(CONCAT('%', :search, '%'))
                   OR LOWER(ii.code) LIKE LOWER(CONCAT('%', :search, '%')))
            ORDER BY ii.itemType ASC, ii.name ASC
            """)
    List<StockBalance> searchByType(
            @Param("itemType") InventoryItemType itemType,
            @Param("search") String search
    );

    default List<StockBalance> searchSummary(InventoryItemType itemType, String search) {
        String s = (search != null && !search.isBlank()) ? search.trim() : "";
        return (itemType == null) ? searchAll(s) : searchByType(itemType, s);
    }

    @Query("""
            SELECT sb FROM StockBalance sb
            JOIN FETCH sb.inventoryItem ii
            WHERE ii.active = true AND sb.quantityOnHand <= ii.reorderLevel
            ORDER BY sb.quantityOnHand ASC
            """)
    List<StockBalance> findLowStockItems();
}

package com.factory.orderaudit.inventory;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InventoryItemRepository extends JpaRepository<InventoryItem, Long> {
    Optional<InventoryItem> findByCode(String code);
    Optional<InventoryItem> findByProductId(Long productId);
    List<InventoryItem> findByItemTypeOrderByNameAsc(InventoryItemType itemType);
    List<InventoryItem> findAllByOrderByItemTypeAscNameAsc();
}

package com.factory.orderaudit.inventory;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InventoryItemRepository extends JpaRepository<InventoryItem, Long> {
    Optional<InventoryItem> findByCode(String code);
    Optional<InventoryItem> findByPackSizeId(Long packSizeId);
    Optional<InventoryItem> findFirstByProductIdAndPackSizeIsNull(Long productId);
    Optional<InventoryItem> findFirstByProductIdOrderByIdAsc(Long productId);
    List<InventoryItem> findByProductIdOrderByIdAsc(Long productId);
    List<InventoryItem> findByItemTypeOrderByNameAsc(InventoryItemType itemType);
    List<InventoryItem> findAllByOrderByItemTypeAscNameAsc();

    default Optional<InventoryItem> resolveFinishedGoodItem(Long productId, Long packSizeId) {
        if (packSizeId != null) {
            Optional<InventoryItem> byPack = findByPackSizeId(packSizeId);
            if (byPack.isPresent()) {
                return byPack;
            }
        }
        return findFirstByProductIdAndPackSizeIsNull(productId)
                .or(() -> findFirstByProductIdOrderByIdAsc(productId));
    }
}

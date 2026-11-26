package com.factory.orderaudit.bom;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemRepository;
import com.factory.orderaudit.inventory.InventoryItemType;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

import static com.factory.orderaudit.bom.BomDtos.*;

@Service
@RequiredArgsConstructor
public class BomService {

    private final BomRepository bomRepository;
    private final ProductRepository productRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final UnitConversionService unitConversionService;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<BomDto> listAll() {
        return bomRepository.findAllDetailed().stream().map(BomDto::from).toList();
    }

    @Transactional(readOnly = true)
    public BomDto get(Long id) {
        BillOfMaterials bom = bomRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + id));
        return BomDto.from(bom);
    }

    @Transactional
    public BomDto create(CreateBomRequest req) {
        User currentUser = userService.getCurrentUser();
        Product product = productRepository.findById(req.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + req.productId()));

        if (req.deactivatePrevious()) {
            bomRepository.findFirstByProductIdAndActiveTrueOrderByVersionNumberDesc(product.getId())
                    .ifPresent(prev -> {
                        prev.setActive(false);
                        bomRepository.save(prev);
                    });
        }

        int nextVersion = bomRepository.findMaxVersionByProductId(product.getId()) + 1;

        BillOfMaterials bom = new BillOfMaterials();
        bom.setProduct(product);
        bom.setVersionNumber(nextVersion);
        bom.setBatchSize(req.batchSize());
        bom.setExpectedOutputQty(req.expectedOutputQty());
        bom.setOutputUnitCode(req.outputUnitCode() != null && !req.outputUnitCode().isBlank()
                ? req.outputUnitCode().trim().toLowerCase()
                : product.getUnitCode());
        bom.setEffectiveDate(req.effectiveDate() != null ? req.effectiveDate() : LocalDate.now());
        bom.setActive(true);
        bom.setNotes(req.notes());
        bom.setCreatedBy(currentUser);

        for (BomItemRequest itemReq : req.items()) {
            InventoryItem item = inventoryItemRepository.findById(itemReq.inventoryItemId())
                    .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found: " + itemReq.inventoryItemId()));
            if (item.getItemType() != InventoryItemType.RAW_MATERIAL
                    && item.getItemType() != InventoryItemType.PACKAGING_MATERIAL) {
                throw new BusinessException("BOM item must be RAW_MATERIAL or PACKAGING_MATERIAL: " + item.getName());
            }
            if (!unitConversionService.areCompatible(itemReq.unitCode(), item.getUnitCode())) {
                throw new BusinessException("BOM unit " + itemReq.unitCode() + " is incompatible with item unit " + item.getUnitCode());
            }
            BomItem bi = new BomItem();
            bi.setBom(bom);
            bi.setInventoryItem(item);
            bi.setItemRole(item.getItemType());
            bi.setStandardQty(itemReq.standardQty());
            bi.setUnitCode(itemReq.unitCode().trim().toLowerCase());
            bi.setPackagingRule(itemReq.packagingRule() != null
                    ? itemReq.packagingRule()
                    : PackagingRule.BOM_PROPORTIONAL);
            bom.getItems().add(bi);
        }

        BillOfMaterials saved = bomRepository.save(bom);
        auditService.log("BOM", saved.getId(), "CREATED",
                "Created BOM v" + saved.getVersionNumber() + " for " + product.getName());
        return BomDto.from(saved);
    }

    @Transactional
    public BomDto setActive(Long bomId, boolean active) {
        BillOfMaterials bom = bomRepository.findDetailedById(bomId)
                .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + bomId));
        bom.setActive(active);
        BillOfMaterials saved = bomRepository.save(bom);
        auditService.log("BOM", saved.getId(), active ? "ACTIVATED" : "DEACTIVATED",
                "BOM v" + saved.getVersionNumber() + " for " + saved.getProduct().getName());
        return BomDto.from(saved);
    }

    public BigDecimal scaleQuantity(BigDecimal standardQty, BigDecimal bomBatchSize, BigDecimal runBatchSize) {
        return standardQty.multiply(runBatchSize).divide(bomBatchSize, 4, RoundingMode.HALF_UP);
    }
}

package com.factory.orderaudit.bom;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemRepository;
import com.factory.orderaudit.inventory.InventoryItemType;
import com.factory.orderaudit.product.*;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

import static com.factory.orderaudit.bom.BomDtos.*;

@Service
@RequiredArgsConstructor
public class BomService {

    private final BomRepository bomRepository;
    private final ProductRepository productRepository;
    private final ProductPackSizeRepository packSizeRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final UnitConversionService unitConversionService;
    private final BomCalculationService bomCalculationService;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<BomDto> listAll() {
        return listAll(null, null, null);
    }

    @Transactional(readOnly = true)
    public List<BomDto> listAll(Long productId, BomStatus status, String search) {
        String q = (search != null && !search.isBlank()) ? search.trim().toLowerCase() : null;
        List<BillOfMaterials> rows = (productId != null)
                ? bomRepository.findByProductIdDetailed(productId)
                : bomRepository.findAllDetailed();

        return rows.stream()
                .filter(b -> status == null || b.getStatus() == status)
                .filter(b -> q == null
                        || b.getBomCode().toLowerCase().contains(q)
                        || b.getProduct().getName().toLowerCase().contains(q)
                        || b.getProduct().getSku().toLowerCase().contains(q)
                        || (b.getPackSize() != null && b.getPackSize().getPackLabel().toLowerCase().contains(q)))
                .map(BomDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public BomDto get(Long id) {
        BillOfMaterials bom = bomRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + id));
        return BomDto.from(bom);
    }

    @Transactional(readOnly = true)
    public List<BomDto> getByProduct(Long productId) {
        if (!productRepository.existsById(productId)) {
            throw new ResourceNotFoundException("Product not found: " + productId);
        }
        return bomRepository.findByProductIdDetailed(productId).stream()
                .map(BomDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BomDto> getVersionHistory(Long bomId) {
        BillOfMaterials bom = bomRepository.findDetailedById(bomId)
                .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + bomId));
        Long packSizeId = bom.getPackSize() != null ? bom.getPackSize().getId() : null;
        return bomRepository.findVersionsByProductAndPack(bom.getProduct().getId(), packSizeId).stream()
                .map(BomDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public BomVersionComparisonDto compareVersions(Long fromBomId, Long toBomId) {
        BillOfMaterials fromBom = bomRepository.findDetailedById(fromBomId)
                .orElseThrow(() -> new ResourceNotFoundException("Source BOM not found: " + fromBomId));
        BillOfMaterials toBom = bomRepository.findDetailedById(toBomId)
                .orElseThrow(() -> new ResourceNotFoundException("Target BOM not found: " + toBomId));

        if (!fromBom.getProduct().getId().equals(toBom.getProduct().getId())) {
            throw new BusinessException("Cannot compare BOMs from different products");
        }
        Long fromPack = fromBom.getPackSize() != null ? fromBom.getPackSize().getId() : null;
        Long toPack = toBom.getPackSize() != null ? toBom.getPackSize().getId() : null;
        if (!Objects.equals(fromPack, toPack)) {
            throw new BusinessException("Cannot compare BOMs belonging to different pack sizes");
        }

        Map<Long, BomItem> fromMap = new LinkedHashMap<>();
        for (BomItem bi : fromBom.getItems()) {
            fromMap.put(bi.getInventoryItem().getId(), bi);
        }
        Map<Long, BomItem> toMap = new LinkedHashMap<>();
        for (BomItem bi : toBom.getItems()) {
            toMap.put(bi.getInventoryItem().getId(), bi);
        }

        Set<Long> allItemIds = new LinkedHashSet<>();
        allItemIds.addAll(fromMap.keySet());
        allItemIds.addAll(toMap.keySet());

        List<BomVersionComparisonItemDto> diffs = new ArrayList<>();
        for (Long itemId : allItemIds) {
            BomItem left = fromMap.get(itemId);
            BomItem right = toMap.get(itemId);
            if (left == null && right != null) {
                diffs.add(new BomVersionComparisonItemDto(
                        itemId, right.getInventoryItem().getCode(), right.getInventoryItem().getName(),
                        right.getItemRole(), "ADDED", null, null, right.getStandardQty(), right.getUnitCode(), right.getStandardQty()
                ));
            } else if (left != null && right == null) {
                diffs.add(new BomVersionComparisonItemDto(
                        itemId, left.getInventoryItem().getCode(), left.getInventoryItem().getName(),
                        left.getItemRole(), "REMOVED", left.getStandardQty(), left.getUnitCode(), null, null, left.getStandardQty().negate()
                ));
            } else if (left != null && right != null) {
                boolean sameUnit = left.getUnitCode().equalsIgnoreCase(right.getUnitCode());
                BigDecimal diff = sameUnit
                        ? right.getStandardQty().subtract(left.getStandardQty())
                        : right.getBaseQty().subtract(left.getBaseQty());
                String change = (!sameUnit || diff.compareTo(BigDecimal.ZERO) != 0 || left.getPackagingRule() != right.getPackagingRule())
                        ? "MODIFIED"
                        : "UNCHANGED";
                diffs.add(new BomVersionComparisonItemDto(
                        itemId, right.getInventoryItem().getCode(), right.getInventoryItem().getName(),
                        right.getItemRole(), change, left.getStandardQty(), left.getUnitCode(),
                        right.getStandardQty(), right.getUnitCode(), diff
                ));
            }
        }

        return new BomVersionComparisonDto(
                fromBom.getId(),
                fromBom.getVersionNumber(),
                fromBom.getStatus(),
                toBom.getId(),
                toBom.getVersionNumber(),
                toBom.getStatus(),
                toBom.getBomCode(),
                toBom.getProduct().getName(),
                toBom.getPackSize() != null ? toBom.getPackSize().getPackLabel() : null,
                fromBom.getExpectedOutputQty(),
                toBom.getExpectedOutputQty(),
                diffs
        );
    }

    @Transactional
    public BomDto create(CreateBomRequest req) {
        User currentUser = userService.getCurrentUser();
        Product product = productRepository.findWithLockById(req.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + req.productId()));

        validateFinishedProduct(product);
        ProductPackSize packSize = resolveAndValidatePackSize(product, req.packSizeId());

        String bomCode = resolveBomCode(req.bomCode(), product, packSize);
        Long packId = packSize != null ? packSize.getId() : null;
        int nextVersion = Math.max(
                bomRepository.findMaxVersionByProductAndPack(product.getId(), packId),
                bomRepository.findMaxVersionByBomCode(bomCode)
        ) + 1;
        if (bomRepository.existsByBomCodeIgnoreCaseAndVersionNumber(bomCode, nextVersion)) {
            throw new BusinessException("BOM code and version already exist: " + bomCode + " v" + nextVersion);
        }

        BillOfMaterials bom = new BillOfMaterials();
        bom.setBomCode(bomCode);
        bom.setProduct(product);
        bom.setPackSize(packSize);
        bom.setVersionNumber(nextVersion);
        bom.setCreatedBy(currentUser);
        bom.setUpdatedBy(currentUser);
        bom.setUpdatedAt(OffsetDateTime.now());

        boolean willActivate = req.activateImmediately() || req.deactivatePrevious();
        if (willActivate) {
            if (req.items() == null || req.items().isEmpty()) {
                throw new BusinessException("BOM must contain at least one component before activation");
            }
            supersedeExistingActive(product.getId(), packId, currentUser);
            bom.applyStatus(BomStatus.ACTIVE);
        } else {
            bom.applyStatus(BomStatus.DRAFT);
        }

        applyValidatedFieldsAndComponents(bom, product, packSize, req);

        BillOfMaterials saved = bomRepository.save(bom);
        auditService.log("BOM", saved.getId(), "BOM_CREATED",
                "Created BOM " + saved.getBomCode() + " v" + saved.getVersionNumber()
                        + " (" + saved.getStatus() + ") for " + product.getName());
        if (saved.getStatus() == BomStatus.ACTIVE) {
            auditService.log("BOM", saved.getId(), "BOM_ACTIVATED",
                    "Activated BOM " + saved.getBomCode() + " v" + saved.getVersionNumber() + " for " + product.getName());
        }
        return BomDto.from(bomRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    @Transactional
    public BomDto updateDraft(Long bomId, CreateBomRequest req) {
        User currentUser = userService.getCurrentUser();
        BillOfMaterials locked = bomRepository.findWithLockById(bomId)
                .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + bomId));
        if (locked.getStatus() != BomStatus.DRAFT) {
            throw new BusinessException("Active or historical BOMs cannot be edited directly (status: "
                    + locked.getStatus() + "). Create a new DRAFT version instead.");
        }

        Product product = productRepository.findWithLockById(locked.getProduct().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + locked.getProduct().getId()));
        if (!product.getId().equals(req.productId())) {
            throw new BusinessException("Finished product cannot be changed on an existing BOM version");
        }
        validateFinishedProduct(product);
        ProductPackSize packSize = resolveAndValidatePackSize(product, req.packSizeId());

        locked.setPackSize(packSize);
        locked.setUpdatedBy(currentUser);
        locked.setUpdatedAt(OffsetDateTime.now());
        locked.getItems().clear();
        bomRepository.flush();

        applyValidatedFieldsAndComponents(locked, product, packSize, req);
        BillOfMaterials saved = bomRepository.save(locked);

        auditService.log("BOM", saved.getId(), "BOM_DRAFT_UPDATED",
                "Updated DRAFT BOM " + saved.getBomCode() + " v" + saved.getVersionNumber()
                        + " for " + product.getName());
        return BomDto.from(bomRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    @Transactional
    public BomDto createNewVersion(Long sourceBomId, CreateBomVersionRequest req) {
        User currentUser = userService.getCurrentUser();
        BillOfMaterials source = bomRepository.findDetailedById(sourceBomId)
                .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + sourceBomId));

        Product product = productRepository.findWithLockById(source.getProduct().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + source.getProduct().getId()));
        validateFinishedProduct(product);
        Long packId = source.getPackSize() != null ? source.getPackSize().getId() : null;
        if (source.getPackSize() != null && !source.getPackSize().isActive()) {
            throw new BusinessException("Pack size is inactive: " + source.getPackSize().getPackLabel());
        }

        int nextVersion = Math.max(
                bomRepository.findMaxVersionByProductAndPack(product.getId(), packId),
                bomRepository.findMaxVersionByBomCode(source.getBomCode())
        ) + 1;

        LocalDate effDate = (req != null && req.effectiveDate() != null) ? req.effectiveDate() : LocalDate.now();
        LocalDate effUntil = (req != null) ? req.effectiveUntil() : null;
        if (effUntil != null && effUntil.isBefore(effDate)) {
            throw new BusinessException("Effective until date cannot be before effective from date");
        }

        BillOfMaterials nextBom = new BillOfMaterials();
        nextBom.setBomCode(source.getBomCode());
        nextBom.setProduct(product);
        nextBom.setPackSize(source.getPackSize());
        nextBom.setVersionNumber(nextVersion);
        nextBom.setBatchSize(source.getBatchSize());
        nextBom.setExpectedOutputQty(source.getExpectedOutputQty());
        nextBom.setOutputUnitCode(source.getOutputUnitCode());
        nextBom.applyStatus(BomStatus.DRAFT);
        nextBom.setEffectiveDate(effDate);
        nextBom.setEffectiveUntil(effUntil);
        String desc = (req != null && req.description() != null && !req.description().isBlank())
                ? req.description().trim()
                : source.getDescription();
        String notes = (req != null && req.notes() != null && !req.notes().isBlank())
                ? req.notes().trim()
                : "Copied from v" + source.getVersionNumber();
        nextBom.setDescription(desc);
        nextBom.setNotes(notes);
        nextBom.setCreatedBy(currentUser);
        nextBom.setUpdatedBy(currentUser);
        nextBom.setUpdatedAt(OffsetDateTime.now());

        for (BomItem srcItem : source.getItems()) {
            BomItem copy = new BomItem();
            copy.setBom(nextBom);
            copy.setInventoryItem(srcItem.getInventoryItem());
            copy.setItemRole(srcItem.getItemRole());
            copy.setStandardQty(srcItem.getStandardQty());
            copy.setBaseQty(srcItem.getBaseQty());
            copy.setUnitCode(srcItem.getUnitCode());
            copy.setPackagingRule(srcItem.getPackagingRule());
            copy.setRemarks(srcItem.getRemarks());
            nextBom.getItems().add(copy);
        }

        BillOfMaterials saved = bomRepository.save(nextBom);
        auditService.log("BOM", saved.getId(), "BOM_VERSION_CREATED",
                "Created DRAFT BOM " + saved.getBomCode() + " v" + saved.getVersionNumber()
                        + " from v" + source.getVersionNumber() + " for " + product.getName());
        return BomDto.from(bomRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    @Transactional
    public BomDto activate(Long bomId) {
        User currentUser = userService.getCurrentUser();
        BillOfMaterials locked = bomRepository.findWithLockById(bomId)
                .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + bomId));
        Product product = productRepository.findWithLockById(locked.getProduct().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + locked.getProduct().getId()));

        BillOfMaterials bom = bomRepository.findDetailedById(bomId).orElse(locked);
        if (bom.getStatus() == BomStatus.ACTIVE) {
            throw new BusinessException("BOM version is already ACTIVE: " + bom.getBomCode() + " v" + bom.getVersionNumber());
        }

        validateFinishedProduct(product);
        if (bom.getPackSize() != null && !bom.getPackSize().isActive()) {
            throw new BusinessException("Cannot activate BOM for inactive pack size: " + bom.getPackSize().getPackLabel());
        }
        if (bom.getItems().isEmpty()) {
            throw new BusinessException("Cannot activate incomplete BOM with zero components");
        }
        if (bom.getExpectedOutputQty() == null || bom.getExpectedOutputQty().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Expected output quantity must be greater than zero before activation");
        }
        if (bom.getEffectiveUntil() != null && bom.getEffectiveUntil().isBefore(bom.getEffectiveDate())) {
            throw new BusinessException("Effective until date cannot be before effective from date");
        }

        for (BomItem bi : bom.getItems()) {
            validateComponentItemActiveAndAllowed(bi.getInventoryItem());
        }

        Long packId = bom.getPackSize() != null ? bom.getPackSize().getId() : null;
        supersedeExistingActive(product.getId(), packId, currentUser);

        bom.applyStatus(BomStatus.ACTIVE);
        bom.setUpdatedBy(currentUser);
        bom.setUpdatedAt(OffsetDateTime.now());
        BillOfMaterials saved = bomRepository.save(bom);

        auditService.log("BOM", saved.getId(), "BOM_ACTIVATED",
                "Activated BOM " + saved.getBomCode() + " v" + saved.getVersionNumber() + " for " + product.getName());
        return BomDto.from(saved);
    }

    @Transactional
    public BomDto deactivate(Long bomId) {
        User currentUser = userService.getCurrentUser();
        BillOfMaterials locked = bomRepository.findWithLockById(bomId)
                .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + bomId));
        productRepository.findWithLockById(locked.getProduct().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + locked.getProduct().getId()));

        BillOfMaterials bom = bomRepository.findDetailedById(bomId).orElse(locked);
        if (bom.getStatus() == BomStatus.INACTIVE) {
            throw new BusinessException("BOM version is already INACTIVE");
        }
        if (bom.getStatus() == BomStatus.SUPERSEDED) {
            throw new BusinessException("SUPERSEDED historical BOM version cannot be deactivated");
        }
        bom.applyStatus(BomStatus.INACTIVE);
        bom.setUpdatedBy(currentUser);
        bom.setUpdatedAt(OffsetDateTime.now());
        BillOfMaterials saved = bomRepository.save(bom);

        auditService.log("BOM", saved.getId(), "BOM_DEACTIVATED",
                "Deactivated BOM " + saved.getBomCode() + " v" + saved.getVersionNumber() + " for " + saved.getProduct().getName());
        return BomDto.from(saved);
    }

    @Transactional
    public BomDto setActive(Long bomId, boolean active) {
        return active ? activate(bomId) : deactivate(bomId);
    }

    public BigDecimal scaleQuantity(BigDecimal standardQty, BigDecimal bomBatchSize, BigDecimal runBatchSize) {
        return bomCalculationService.scaleQuantity(standardQty, bomBatchSize, runBatchSize);
    }

    private void supersedeExistingActive(Long productId, Long packSizeId, User actor) {
        List<BillOfMaterials> existingActives = bomRepository.findActiveByProductAndPack(productId, packSizeId);
        for (BillOfMaterials prev : existingActives) {
            prev.applyStatus(BomStatus.SUPERSEDED);
            if (prev.getEffectiveUntil() == null) {
                prev.setEffectiveUntil(LocalDate.now());
            }
            prev.setUpdatedBy(actor);
            prev.setUpdatedAt(OffsetDateTime.now());
            bomRepository.save(prev);
        }
        bomRepository.flush();
    }

    private void applyValidatedFieldsAndComponents(
            BillOfMaterials bom,
            Product product,
            ProductPackSize packSize,
            CreateBomRequest req
    ) {
        BigDecimal batchSize = req.batchSize() != null ? req.batchSize() : BigDecimal.ONE;
        if (batchSize.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Batch size must be greater than zero");
        }
        if (req.expectedOutputQty() == null || req.expectedOutputQty().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Expected output quantity must be greater than zero");
        }

        String rawOutputUnit = (req.outputUnitCode() != null && !req.outputUnitCode().isBlank())
                ? req.outputUnitCode()
                : (packSize != null ? packSize.getUnitCode() : product.getUnitCode());
        String outputUnit = unitConversionService.requireValidUnit(rawOutputUnit);

        LocalDate effFrom = req.effectiveDate() != null ? req.effectiveDate() : LocalDate.now();
        LocalDate effUntil = req.effectiveUntil();
        if (effUntil != null && effUntil.isBefore(effFrom)) {
            throw new BusinessException("Effective until date cannot be before effective from date");
        }

        bom.setBatchSize(batchSize);
        bom.setExpectedOutputQty(req.expectedOutputQty());
        bom.setOutputUnitCode(outputUnit);
        bom.setEffectiveDate(effFrom);
        bom.setEffectiveUntil(effUntil);
        String desc = (req.description() != null && !req.description().isBlank())
                ? req.description().trim()
                : (req.notes() != null && !req.notes().isBlank() ? req.notes().trim() : null);
        bom.setDescription(desc);
        bom.setNotes(req.notes() != null && !req.notes().isBlank() ? req.notes().trim() : desc);

        List<BomItemRequest> itemRequests = req.items() != null ? req.items() : List.of();
        Set<Long> seenItems = new HashSet<>();
        Integer packetsPerCarton = packSize != null ? packSize.getPacketsPerCarton() : product.getPacketsPerCarton();

        for (BomItemRequest itemReq : itemRequests) {
            if (itemReq.standardQty() == null || itemReq.standardQty().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException("Component quantity must be greater than zero");
            }
            if (!seenItems.add(itemReq.inventoryItemId())) {
                throw new BusinessException("Duplicate component is not allowed in the same BOM version (item ID: "
                        + itemReq.inventoryItemId() + ")");
            }
            InventoryItem item = inventoryItemRepository.findById(itemReq.inventoryItemId())
                    .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found: " + itemReq.inventoryItemId()));
            validateComponentItemActiveAndAllowed(item);

            String normalizedItemUnit = unitConversionService.requireValidUnit(itemReq.unitCode());
            if (!unitConversionService.areCompatible(normalizedItemUnit, item.getUnitCode())) {
                throw new BusinessException("BOM unit " + itemReq.unitCode()
                        + " is incompatible with component base unit " + item.getUnitCode()
                        + " for " + item.getName());
            }

            BigDecimal baseQty = unitConversionService.convert(
                    itemReq.standardQty(), normalizedItemUnit, item.getUnitCode(), packetsPerCarton);

            BomItem bi = new BomItem();
            bi.setBom(bom);
            bi.setInventoryItem(item);
            bi.setItemRole(item.getItemType());
            bi.setStandardQty(itemReq.standardQty());
            bi.setBaseQty(baseQty);
            bi.setUnitCode(normalizedItemUnit);
            bi.setPackagingRule(itemReq.packagingRule() != null
                    ? itemReq.packagingRule()
                    : PackagingRule.BOM_PROPORTIONAL);
            bi.setRemarks(itemReq.remarks() != null && !itemReq.remarks().isBlank() ? itemReq.remarks().trim() : null);
            bom.getItems().add(bi);
        }
    }

    private void validateFinishedProduct(Product product) {
        if (!product.isActive()) {
            throw new BusinessException("Cannot create or activate BOM for inactive product: " + product.getName());
        }
        if (product.getProductType() != ProductType.FINISHED_GOOD) {
            throw new BusinessException("BOM output product must be FINISHED_GOOD (found "
                    + product.getProductType() + " for " + product.getName() + ")");
        }
    }

    private ProductPackSize resolveAndValidatePackSize(Product product, Long packSizeId) {
        if (packSizeId == null) {
            return null;
        }
        ProductPackSize packSize = packSizeRepository.findById(packSizeId)
                .orElseThrow(() -> new ResourceNotFoundException("Pack size not found: " + packSizeId));
        if (!packSize.getProduct().getId().equals(product.getId())) {
            throw new BusinessException("Selected pack size does not belong to finished product " + product.getName());
        }
        if (!packSize.isActive()) {
            throw new BusinessException("Selected pack size is inactive: " + packSize.getPackLabel());
        }
        return packSize;
    }

    private void validateComponentItemActiveAndAllowed(InventoryItem item) {
        if (!item.isActive() || (item.getProduct() != null && !item.getProduct().isActive())) {
            throw new BusinessException("BOM component is inactive: " + item.getName());
        }
        if (item.getItemType() != InventoryItemType.RAW_MATERIAL
                && item.getItemType() != InventoryItemType.PACKAGING_MATERIAL) {
            throw new BusinessException("BOM component must be RAW_MATERIAL or PACKAGING_MATERIAL (found "
                    + item.getItemType() + " for " + item.getName() + ")");
        }
    }

    private String resolveBomCode(String suppliedCode, Product product, ProductPackSize packSize) {
        if (suppliedCode != null && !suppliedCode.isBlank()) {
            return suppliedCode.trim().toUpperCase();
        }
        if (packSize != null) {
            String compactLabel = packSize.getPackLabel().trim().replaceAll("\\s+", "").toUpperCase();
            return "BOM-" + product.getSku().toUpperCase() + "-" + compactLabel;
        }
        return "BOM-" + product.getSku().toUpperCase();
    }
}

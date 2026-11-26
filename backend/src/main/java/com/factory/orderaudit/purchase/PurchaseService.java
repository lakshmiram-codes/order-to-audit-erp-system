package com.factory.orderaudit.purchase;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.supplier.Supplier;
import com.factory.orderaudit.supplier.SupplierRepository;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static com.factory.orderaudit.purchase.PurchaseDtos.*;

@Service
@RequiredArgsConstructor
public class PurchaseService {

    private final PurchaseRepository purchaseRepository;
    private final SupplierRepository supplierRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final StockLedgerRepository stockLedgerRepository;
    private final InventoryService inventoryService;
    private final UnitConversionService unitConversionService;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional
    public PurchaseDto createPurchase(CreatePurchaseRequest req) {
        User currentUser = userService.getCurrentUser();
        Purchase purchase = new Purchase();
        purchase.setPurchaseNumber("PO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        purchase.setCreatedBy(currentUser);
        purchase.setStatus(PurchaseStatus.DRAFT);

        applyValidatedPurchaseFields(purchase, req, null);

        Purchase saved = purchaseRepository.save(purchase);
        auditService.log("PURCHASE", saved.getId(), "CREATED",
                saved.getPurchaseNumber() + " from " + saved.getSupplier().getName() + " total=" + saved.getTotalAmount());

        if (req.receiveImmediately()) {
            return receivePurchase(saved.getId());
        }
        return PurchaseDto.from(saved);
    }

    @Transactional
    public PurchaseDto updateDraftPurchase(Long purchaseId, CreatePurchaseRequest req) {
        Purchase purchase = purchaseRepository.findWithLockById(purchaseId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found: " + purchaseId));
        if (purchase.getStatus() != PurchaseStatus.DRAFT) {
            throw new BusinessException("Only DRAFT purchases can be edited; current status: " + purchase.getStatus());
        }

        purchase.getItems().clear();
        applyValidatedPurchaseFields(purchase, req, purchase.getId());
        Purchase saved = purchaseRepository.save(purchase);
        auditService.log("PURCHASE", saved.getId(), "UPDATED",
                saved.getPurchaseNumber() + " draft updated; total=" + saved.getTotalAmount());
        return PurchaseDto.from(purchaseRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    @Transactional
    public PurchaseDto receivePurchase(Long purchaseId) {
        User currentUser = userService.getCurrentUser();
        Purchase locked = purchaseRepository.findWithLockById(purchaseId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found: " + purchaseId));

        if (locked.getStatus() != PurchaseStatus.DRAFT) {
            throw new BusinessException("Purchase cannot be received from status " + locked.getStatus()
                    + " (" + locked.getPurchaseNumber() + ")");
        }
        if (stockLedgerRepository.existsBySourceDocTypeAndSourceDocIdAndTransactionType(
                "PURCHASE", locked.getId(), StockTransactionType.PURCHASE_RECEIPT)) {
            throw new BusinessException("Duplicate goods receipt detected for purchase " + locked.getPurchaseNumber());
        }

        Purchase purchase = purchaseRepository.findDetailedById(purchaseId).orElse(locked);
        if (!purchase.getSupplier().isActive()) {
            throw new BusinessException("Cannot receive purchase for inactive supplier: " + purchase.getSupplier().getName());
        }

        // Acquire inventory pessimistic locks in deterministic item-ID order to prevent deadlocks
        List<PurchaseItem> sortedItems = purchase.getItems().stream()
                .sorted(Comparator.comparing(pi -> pi.getInventoryItem().getId()))
                .toList();

        LocalDate today = LocalDate.now();
        purchase.setStatus(PurchaseStatus.RECEIVED);
        purchase.setReceivedDate(today);
        purchase.setReceivedAt(OffsetDateTime.now());
        purchase.setReceivedBy(currentUser);
        Purchase saved = purchaseRepository.save(purchase);

        for (PurchaseItem pi : sortedItems) {
            InventoryItem item = pi.getInventoryItem();
            if (!item.isActive() || (item.getProduct() != null && !item.getProduct().isActive())) {
                throw new BusinessException("Cannot receive inactive inventory item or product: " + item.getName());
            }
            inventoryService.recordReceipt(
                    item.getId(),
                    pi.getQuantity(),
                    pi.getUnitCode(),
                    pi.getUnitRate(),
                    StockTransactionType.PURCHASE_RECEIPT,
                    "PURCHASE",
                    saved.getId(),
                    saved.getPurchaseNumber(),
                    saved.getPurchaseDate(),
                    currentUser,
                    "Purchase receipt from " + saved.getSupplier().getName()
                            + (pi.getBatchNumber() != null ? " (Batch " + pi.getBatchNumber() + ")" : "")
            );
        }

        auditService.log("PURCHASE", saved.getId(), "RECEIVED",
                saved.getPurchaseNumber() + " received into stock by " + currentUser.getUsername());
        return PurchaseDto.from(saved);
    }

    @Transactional
    public PurchaseDto cancelPurchase(Long purchaseId, String reason) {
        User currentUser = userService.getCurrentUser();
        Purchase locked = purchaseRepository.findWithLockById(purchaseId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found: " + purchaseId));
        if (locked.getStatus() != PurchaseStatus.DRAFT) {
            throw new BusinessException("Only DRAFT purchases can be cancelled; received purchases require audited reversal.");
        }
        String note = (reason != null && !reason.isBlank()) ? reason.trim() : "Cancelled before receipt";
        locked.setStatus(PurchaseStatus.CANCELLED);
        locked.setNotes(locked.getNotes() != null ? locked.getNotes() + " | Cancelled: " + note : "Cancelled: " + note);
        Purchase saved = purchaseRepository.save(locked);

        auditService.log("PURCHASE", saved.getId(), "CANCELLED",
                saved.getPurchaseNumber() + " cancelled by " + currentUser.getUsername() + ": " + note);
        return PurchaseDto.from(purchaseRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    @Transactional
    public PurchaseDto reversePurchase(Long purchaseId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("Reversal reason is required");
        }
        User currentUser = userService.getCurrentUser();
        Purchase locked = purchaseRepository.findWithLockById(purchaseId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found: " + purchaseId));
        if (locked.getStatus() != PurchaseStatus.RECEIVED) {
            throw new BusinessException("Only RECEIVED purchases can be reversed; current status: " + locked.getStatus());
        }
        if (stockLedgerRepository.existsBySourceDocTypeAndSourceDocIdAndTransactionType(
                "PURCHASE_REVERSAL", locked.getId(), StockTransactionType.STOCK_REVERSAL)) {
            throw new BusinessException("Purchase already reversed: " + locked.getPurchaseNumber());
        }

        Purchase purchase = purchaseRepository.findDetailedById(purchaseId).orElse(locked);
        List<PurchaseItem> sortedItems = purchase.getItems().stream()
                .sorted(Comparator.comparing(pi -> pi.getInventoryItem().getId()))
                .toList();

        for (PurchaseItem pi : sortedItems) {
            InventoryItem item = pi.getInventoryItem();
            BigDecimal baseQty = pi.getBaseQuantity() != null
                    ? pi.getBaseQuantity()
                    : unitConversionService.convert(pi.getQuantity(), pi.getUnitCode(), item.getUnitCode());
            inventoryService.reverseReceipt(
                    item.getId(),
                    baseQty,
                    pi.getLineTotal(),
                    "PURCHASE_REVERSAL",
                    purchase.getId(),
                    purchase.getPurchaseNumber(),
                    LocalDate.now(),
                    currentUser,
                    "Purchase reversal (" + purchase.getPurchaseNumber() + "): " + reason.trim()
            );
        }

        purchase.setStatus(PurchaseStatus.REVERSED);
        purchase.setNotes((purchase.getNotes() != null ? purchase.getNotes() + " | " : "") + "Reversed: " + reason.trim());
        Purchase saved = purchaseRepository.save(purchase);

        auditService.log("PURCHASE", saved.getId(), "REVERSED",
                saved.getPurchaseNumber() + " reversed by " + currentUser.getUsername() + ": " + reason.trim());
        return PurchaseDto.from(saved);
    }

    @Transactional(readOnly = true)
    public List<PurchaseDto> list(LocalDate fromDate, LocalDate toDate) {
        return list(fromDate, toDate, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<PurchaseDto> list(
            LocalDate fromDate,
            LocalDate toDate,
            PurchaseStatus status,
            Long supplierId,
            String search
    ) {
        String q = (search != null && !search.isBlank()) ? search.trim().toLowerCase() : null;
        return purchaseRepository.search(fromDate, toDate).stream()
                .filter(p -> status == null || p.getStatus() == status)
                .filter(p -> supplierId == null || p.getSupplier().getId().equals(supplierId))
                .filter(p -> q == null
                        || p.getPurchaseNumber().toLowerCase().contains(q)
                        || p.getSupplier().getName().toLowerCase().contains(q)
                        || (p.getSupplierInvoiceNo() != null && p.getSupplierInvoiceNo().toLowerCase().contains(q)))
                .map(PurchaseDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public PurchaseDto get(Long id) {
        Purchase p = purchaseRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found: " + id));
        return PurchaseDto.from(p);
    }

    private void applyValidatedPurchaseFields(Purchase purchase, CreatePurchaseRequest req, Long existingPurchaseId) {
        Supplier supplier = supplierRepository.findById(req.supplierId())
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found: " + req.supplierId()));
        if (!supplier.isActive()) {
            throw new BusinessException("Cannot create purchase for inactive supplier: " + supplier.getName());
        }

        String invoiceNo = (req.supplierInvoiceNo() != null && !req.supplierInvoiceNo().isBlank())
                ? req.supplierInvoiceNo().trim()
                : null;
        if (invoiceNo != null && existingPurchaseId == null
                && purchaseRepository.existsBySupplierIdAndSupplierInvoiceNoIgnoreCaseAndStatusNot(
                        supplier.getId(), invoiceNo, PurchaseStatus.CANCELLED)) {
            throw new BusinessException("Duplicate supplier invoice number '" + invoiceNo + "' for supplier " + supplier.getName());
        }

        LocalDate purchaseDate = req.purchaseDate() != null ? req.purchaseDate() : LocalDate.now();
        if (req.supplierInvoiceDate() != null && req.supplierInvoiceDate().isAfter(purchaseDate)) {
            throw new BusinessException("Supplier invoice date cannot be after purchase entry date");
        }

        BigDecimal tax = req.taxAmount() != null ? req.taxAmount().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (tax.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Tax amount cannot be negative");
        }

        purchase.setSupplier(supplier);
        purchase.setPurchaseDate(purchaseDate);
        purchase.setSupplierInvoiceNo(invoiceNo);
        purchase.setSupplierInvoiceDate(req.supplierInvoiceDate());
        purchase.setNotes(req.notes() != null && !req.notes().isBlank() ? req.notes().trim() : null);

        BigDecimal subtotal = BigDecimal.ZERO;
        for (PurchaseItemRequest itemReq : req.items()) {
            if (itemReq.quantity() == null || itemReq.quantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException("Purchase line quantity must be greater than zero");
            }
            if (itemReq.unitRate() == null || itemReq.unitRate().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("Purchase unit rate cannot be negative");
            }

            InventoryItem item = inventoryItemRepository.findById(itemReq.inventoryItemId())
                    .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found: " + itemReq.inventoryItemId()));
            if (!item.isActive() || (item.getProduct() != null && !item.getProduct().isActive())) {
                throw new BusinessException("Cannot purchase inactive item or product: " + item.getName());
            }
            if (item.getItemType() != InventoryItemType.RAW_MATERIAL
                    && item.getItemType() != InventoryItemType.PACKAGING_MATERIAL) {
                throw new BusinessException("Only RAW_MATERIAL and PACKAGING_MATERIAL items can be purchased (found " + item.getItemType() + ")");
            }

            String unit = (itemReq.unitCode() != null && !itemReq.unitCode().isBlank())
                    ? itemReq.unitCode().trim().toLowerCase()
                    : item.getUnitCode();
            BigDecimal baseQty = unitConversionService.convert(itemReq.quantity(), unit, item.getUnitCode());
            BigDecimal lineTotal = itemReq.quantity().multiply(itemReq.unitRate()).setScale(2, RoundingMode.HALF_UP);

            PurchaseItem pi = new PurchaseItem();
            pi.setPurchase(purchase);
            pi.setInventoryItem(item);
            pi.setQuantity(itemReq.quantity());
            pi.setBaseQuantity(baseQty);
            pi.setUnitCode(unit);
            pi.setUnitRate(itemReq.unitRate());
            pi.setLineTotal(lineTotal);
            pi.setBatchNumber(itemReq.batchNumber() != null && !itemReq.batchNumber().isBlank() ? itemReq.batchNumber().trim() : null);
            pi.setExpiryDate(itemReq.expiryDate());
            pi.setRemarks(itemReq.remarks() != null && !itemReq.remarks().isBlank() ? itemReq.remarks().trim() : null);
            purchase.getItems().add(pi);

            subtotal = subtotal.add(lineTotal);
        }

        purchase.setSubtotal(subtotal.setScale(2, RoundingMode.HALF_UP));
        purchase.setTaxAmount(tax);
        purchase.setTotalAmount(subtotal.add(tax).setScale(2, RoundingMode.HALF_UP));
    }
}

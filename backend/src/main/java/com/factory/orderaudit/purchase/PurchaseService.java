package com.factory.orderaudit.purchase;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemRepository;
import com.factory.orderaudit.inventory.InventoryService;
import com.factory.orderaudit.inventory.StockTransactionType;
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
import java.util.List;
import java.util.UUID;

import static com.factory.orderaudit.purchase.PurchaseDtos.*;

@Service
@RequiredArgsConstructor
public class PurchaseService {

    private final PurchaseRepository purchaseRepository;
    private final SupplierRepository supplierRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryService inventoryService;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional
    public PurchaseDto createPurchase(CreatePurchaseRequest req) {
        User currentUser = userService.getCurrentUser();
        Supplier supplier = supplierRepository.findById(req.supplierId())
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found: " + req.supplierId()));
        if (!supplier.isActive()) {
            throw new BusinessException("Cannot create purchase for inactive supplier: " + supplier.getName());
        }

        Purchase purchase = new Purchase();
        purchase.setPurchaseNumber("PO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        purchase.setSupplier(supplier);
        purchase.setPurchaseDate(req.purchaseDate() != null ? req.purchaseDate() : LocalDate.now());
        purchase.setSupplierInvoiceNo(req.supplierInvoiceNo());
        purchase.setNotes(req.notes());
        purchase.setCreatedBy(currentUser);
        purchase.setStatus(PurchaseStatus.DRAFT);

        BigDecimal subtotal = BigDecimal.ZERO;
        for (PurchaseItemRequest itemReq : req.items()) {
            InventoryItem item = inventoryItemRepository.findById(itemReq.inventoryItemId())
                    .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found: " + itemReq.inventoryItemId()));
            if (!item.isActive() || (item.getProduct() != null && !item.getProduct().isActive())) {
                throw new BusinessException("Cannot purchase inactive item or product: " + item.getName());
            }
            String unit = (itemReq.unitCode() != null && !itemReq.unitCode().isBlank())
                    ? itemReq.unitCode().trim().toLowerCase()
                    : item.getUnitCode();

            BigDecimal lineTotal = itemReq.quantity().multiply(itemReq.unitRate()).setScale(2, RoundingMode.HALF_UP);
            PurchaseItem pi = new PurchaseItem();
            pi.setPurchase(purchase);
            pi.setInventoryItem(item);
            pi.setQuantity(itemReq.quantity());
            pi.setUnitCode(unit);
            pi.setUnitRate(itemReq.unitRate());
            pi.setLineTotal(lineTotal);
            pi.setBatchNumber(itemReq.batchNumber());
            pi.setExpiryDate(itemReq.expiryDate());
            purchase.getItems().add(pi);

            subtotal = subtotal.add(lineTotal);
        }

        BigDecimal tax = req.taxAmount() != null ? req.taxAmount().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        purchase.setSubtotal(subtotal.setScale(2, RoundingMode.HALF_UP));
        purchase.setTaxAmount(tax);
        purchase.setTotalAmount(subtotal.add(tax).setScale(2, RoundingMode.HALF_UP));

        Purchase saved = purchaseRepository.save(purchase);
        auditService.log("PURCHASE", saved.getId(), "CREATED",
                saved.getPurchaseNumber() + " from " + supplier.getName() + " total=" + saved.getTotalAmount());

        if (req.receiveImmediately()) {
            return receivePurchase(saved.getId());
        }
        return PurchaseDto.from(saved);
    }

    @Transactional
    public PurchaseDto receivePurchase(Long purchaseId) {
        User currentUser = userService.getCurrentUser();
        Purchase purchase = purchaseRepository.findDetailedById(purchaseId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found: " + purchaseId));

        if (purchase.getStatus() == PurchaseStatus.RECEIVED) {
            throw new BusinessException("Purchase already received: " + purchase.getPurchaseNumber());
        }

        purchase.setStatus(PurchaseStatus.RECEIVED);
        purchase.setReceivedAt(OffsetDateTime.now());
        purchase.setReceivedBy(currentUser);
        Purchase saved = purchaseRepository.save(purchase);

        for (PurchaseItem pi : saved.getItems()) {
            inventoryService.recordReceipt(
                    pi.getInventoryItem().getId(),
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
            );
        }

        auditService.log("PURCHASE", saved.getId(), "RECEIVED",
                saved.getPurchaseNumber() + " received into stock");
        return PurchaseDto.from(saved);
    }

    @Transactional(readOnly = true)
    public List<PurchaseDto> list(LocalDate fromDate, LocalDate toDate) {
        return purchaseRepository.search(fromDate, toDate).stream()
                .map(PurchaseDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public PurchaseDto get(Long id) {
        Purchase p = purchaseRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found: " + id));
        return PurchaseDto.from(p);
    }
}

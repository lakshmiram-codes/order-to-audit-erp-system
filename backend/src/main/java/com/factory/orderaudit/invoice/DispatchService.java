package com.factory.orderaudit.invoice;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ConflictException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemRepository;
import com.factory.orderaudit.inventory.InventoryService;
import com.factory.orderaudit.inventory.StockLedger;
import com.factory.orderaudit.inventory.StockLedgerRepository;
import com.factory.orderaudit.inventory.StockTransactionType;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.sales.OrderStatus;
import com.factory.orderaudit.sales.SalesOrder;
import com.factory.orderaudit.sales.SalesOrderItem;
import com.factory.orderaudit.sales.SalesOrderRepository;
import com.factory.orderaudit.user.RoleName;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.factory.orderaudit.invoice.InvoiceDtos.*;

@Service
@RequiredArgsConstructor
public class DispatchService {

    private final DispatchRepository dispatchRepository;
    private final InvoiceRepository invoiceRepository;
    private final SalesOrderRepository salesOrderRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryService inventoryService;
    private final StockLedgerRepository stockLedgerRepository;
    private final UnitConversionService unitConversionService;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional
    public DispatchDto createAndConfirmFullDispatchForInvoice(Long invoiceId, CreateDispatchRequest req) {
        return createDispatch(new CreateDispatchStandaloneRequest(
                invoiceId,
                null,
                req != null ? req.dispatchDate() : null,
                req != null ? req.vehicleNumber() : null,
                req != null ? req.transporterName() : null,
                req != null ? req.remarks() : null,
                true,
                null
        ));
    }

    @Transactional
    public DispatchDto createDispatch(CreateDispatchStandaloneRequest req) {
        User currentUser = userService.getCurrentUser();
        Invoice invoice = resolveLockedInvoice(req);
        SalesOrder lockedOrder = salesOrderRepository.findWithLockById(invoice.getSalesOrder().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Sales order not found for invoice"));
        SalesOrder order = salesOrderRepository.findDetailedById(lockedOrder.getId()).orElse(lockedOrder);
        Invoice detailedInvoice = invoiceRepository.findDetailedById(invoice.getId()).orElse(invoice);

        if (detailedInvoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessException("Cannot dispatch a cancelled invoice");
        }
        if (order.getStatus() == OrderStatus.REJECTED || order.getStatus() == OrderStatus.CANCELLED) {
            throw new BusinessException("Cannot dispatch a rejected or cancelled sales order");
        }
        if (order.getStatus() == OrderStatus.DISPATCHED) {
            throw new ConflictException("Order " + order.getOrderNumber() + " is already fully dispatched");
        }
        if (order.getStatus() != OrderStatus.INVOICED && order.getStatus() != OrderStatus.PARTIALLY_DISPATCHED) {
            throw new BusinessException("Order must be approved and invoiced before dispatch (status: " + order.getStatus() + ")");
        }

        List<Dispatch> existingDispatches = dispatchRepository.findDetailedByInvoiceId(detailedInvoice.getId());
        Map<Long, BigDecimal> pendingDraftQtyByOrderItem = new HashMap<>();
        for (Dispatch ed : existingDispatches) {
            if (ed.getStatus() == DispatchStatus.DRAFT) {
                for (DispatchItem di : ed.getItems()) {
                    pendingDraftQtyByOrderItem.merge(di.getSalesOrderItem().getId(), di.getQuantity(), BigDecimal::add);
                }
            }
        }

        Map<Long, InvoiceItem> invoiceItemByOrderItemId = detailedInvoice.getItems().stream()
                .filter(ii -> ii.getSalesOrderItemId() != null)
                .collect(Collectors.toMap(InvoiceItem::getSalesOrderItemId, Function.identity(), (a, b) -> a));

        LocalDate dispatchDate = req.dispatchDate() != null ? req.dispatchDate() : LocalDate.now();
        String dispatchNumber = "DSP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        Dispatch dispatch = new Dispatch();
        dispatch.setDispatchNumber(dispatchNumber);
        dispatch.setSalesOrder(order);
        dispatch.setInvoice(detailedInvoice);
        dispatch.setStatus(DispatchStatus.DRAFT);
        dispatch.setDispatchDate(dispatchDate);
        dispatch.setVehicleNumber(trimOrNull(req.vehicleNumber()));
        dispatch.setTransporterName(trimOrNull(req.transporterName()));
        dispatch.setRemarks(trimOrNull(req.remarks()));
        dispatch.setDispatchedBy(currentUser);
        dispatch.setUpdatedAt(OffsetDateTime.now());

        if (req.items() == null || req.items().isEmpty()) {
            for (SalesOrderItem soi : order.getItems()) {
                BigDecimal alreadyReservedInDraft = pendingDraftQtyByOrderItem.getOrDefault(soi.getId(), BigDecimal.ZERO);
                BigDecimal availableToDispatch = soi.getRemainingQuantity().subtract(alreadyReservedInDraft);
                if (availableToDispatch.compareTo(BigDecimal.ZERO) > 0) {
                    dispatch.getItems().add(buildDispatchItem(
                            dispatch, soi, findInvoiceItem(invoiceItemByOrderItemId, detailedInvoice, soi), availableToDispatch));
                }
            }
            if (dispatch.getItems().isEmpty()) {
                throw new ConflictException("No remaining quantity available to dispatch for invoice "
                        + detailedInvoice.getInvoiceNumber());
            }
        } else {
            Set<Long> seenOrderItemIds = new HashSet<>();
            for (DispatchItemRequest lineReq : req.items()) {
                if (lineReq.quantity() == null || lineReq.quantity().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BusinessException("Dispatch quantity must be greater than zero");
                }
                SalesOrderItem soi = resolveOrderItem(order, lineReq);
                if (!seenOrderItemIds.add(soi.getId())) {
                    throw new BusinessException("Duplicate order item in dispatch request: " + soi.getProduct().getName());
                }
                int cartonsFactor = soi.getPackSize() != null
                        ? soi.getPackSize().getPacketsPerCarton()
                        : soi.getProduct().getPacketsPerCarton();
                String unit = (lineReq.unitCode() != null && !lineReq.unitCode().isBlank())
                        ? lineReq.unitCode().trim().toLowerCase()
                        : soi.getUnitCode();
                BigDecimal qtyInOrderUnit = unitConversionService.convert(
                        lineReq.quantity(), unit, soi.getUnitCode(), cartonsFactor);

                BigDecimal alreadyDrafted = pendingDraftQtyByOrderItem.getOrDefault(soi.getId(), BigDecimal.ZERO);
                BigDecimal maxAllowed = soi.getRemainingQuantity().subtract(alreadyDrafted);
                if (qtyInOrderUnit.compareTo(maxAllowed) > 0) {
                    throw new BusinessException("Dispatch quantity (" + qtyInOrderUnit + ") exceeds remaining order quantity ("
                            + maxAllowed + ") for " + soi.getProduct().getName());
                }
                dispatch.getItems().add(buildDispatchItem(
                        dispatch, soi, findInvoiceItem(invoiceItemByOrderItemId, detailedInvoice, soi), qtyInOrderUnit));
            }
        }

        Dispatch saved = dispatchRepository.save(dispatch);
        auditService.log("DISPATCH", saved.getId(), "DISPATCH_CREATED",
                dispatchNumber + " created for invoice " + detailedInvoice.getInvoiceNumber()
                        + " (order " + order.getOrderNumber() + ")");

        if (Boolean.TRUE.equals(req.confirmImmediately())) {
            return confirmDispatchInternal(saved.getId(), currentUser);
        }
        return DispatchDto.from(dispatchRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    @Transactional
    public DispatchDto confirmDispatch(Long dispatchId) {
        User currentUser = userService.getCurrentUser();
        return confirmDispatchInternal(dispatchId, currentUser);
    }

    private DispatchDto confirmDispatchInternal(Long dispatchId, User currentUser) {
        Dispatch lockedDispatch = dispatchRepository.findWithLockById(dispatchId)
                .orElseThrow(() -> new ResourceNotFoundException("Dispatch not found: " + dispatchId));
        if (lockedDispatch.getStatus() == DispatchStatus.CONFIRMED) {
            throw new ConflictException("Dispatch " + lockedDispatch.getDispatchNumber() + " is already confirmed");
        }

        Dispatch dispatch = dispatchRepository.findDetailedById(dispatchId).orElse(lockedDispatch);
        Invoice invoice = invoiceRepository.findWithLockById(dispatch.getInvoice().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found for dispatch"));
        SalesOrder lockedOrder = salesOrderRepository.findWithLockById(dispatch.getSalesOrder().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Sales order not found for dispatch"));
        SalesOrder order = salesOrderRepository.findDetailedById(lockedOrder.getId()).orElse(lockedOrder);

        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessException("Cannot confirm dispatch for a cancelled invoice");
        }
        if (order.getStatus() == OrderStatus.REJECTED || order.getStatus() == OrderStatus.CANCELLED) {
            throw new BusinessException("Cannot confirm dispatch for a rejected or cancelled order");
        }

        record ItemWithFg(DispatchItem dispatchItem, InventoryItem fgItem) {}
        List<ItemWithFg> resolved = new ArrayList<>();
        for (DispatchItem di : dispatch.getItems()) {
            SalesOrderItem soi = di.getSalesOrderItem();
            if (di.getQuantity().compareTo(soi.getRemainingQuantity()) > 0) {
                throw new BusinessException("Dispatch quantity (" + di.getQuantity()
                        + ") exceeds remaining order quantity (" + soi.getRemainingQuantity() + ") for " + di.getProduct().getName());
            }
            Long packSizeId = di.getPackSize() != null ? di.getPackSize().getId() : null;
            InventoryItem fgItem = inventoryItemRepository.resolveFinishedGoodItem(di.getProduct().getId(), packSizeId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Finished goods inventory item missing for product: " + di.getProduct().getName()));
            resolved.add(new ItemWithFg(di, fgItem));
        }

        // Lock inventory items in ascending inventoryItemId order to prevent deadlocks
        resolved.sort(Comparator.comparing(r -> r.fgItem().getId()));

        Map<Long, Long> fgItemIdByDispatchItemId = new HashMap<>();
        for (ItemWithFg entry : resolved) {
            DispatchItem di = entry.dispatchItem();
            InventoryItem fgItem = entry.fgItem();
            fgItemIdByDispatchItemId.put(di.getId(), fgItem.getId());
            inventoryService.consumeStock(
                    fgItem.getId(),
                    di.getQuantity(),
                    di.getUnitCode(),
                    StockTransactionType.DISPATCH,
                    "INVOICE_DISPATCH",
                    dispatch.getId(),
                    dispatch.getDispatchNumber(),
                    dispatch.getDispatchDate(),
                    currentUser,
                    "Dispatched against " + invoice.getInvoiceNumber() + " (" + dispatch.getDispatchNumber() + ")"
            );
            SalesOrderItem soi = di.getSalesOrderItem();
            soi.setDispatchedQuantity(soi.getDispatchedQuantity().add(di.getQuantity()));
        }

        Map<Long, Deque<Long>> ledgerIdsByFgItem = new HashMap<>();
        for (StockLedger sl : stockLedgerRepository.findBySourceDocOrderByIdAsc("INVOICE_DISPATCH", dispatch.getId())) {
            ledgerIdsByFgItem.computeIfAbsent(sl.getInventoryItem().getId(), k -> new ArrayDeque<>()).add(sl.getId());
        }
        for (DispatchItem di : dispatch.getItems()) {
            Long expectedFgId = fgItemIdByDispatchItemId.get(di.getId());
            if (expectedFgId != null) {
                Deque<Long> queue = ledgerIdsByFgItem.get(expectedFgId);
                if (queue != null && !queue.isEmpty()) {
                    di.setStockLedgerId(queue.pollFirst());
                }
            }
        }

        boolean allDispatched = order.getItems().stream()
                .allMatch(i -> i.getRemainingQuantity().compareTo(BigDecimal.ZERO) == 0);
        if (allDispatched) {
            order.setStatus(OrderStatus.DISPATCHED);
            invoice.setFulfilmentStatus("DISPATCHED");
        } else {
            order.setStatus(OrderStatus.PARTIALLY_DISPATCHED);
            invoice.setFulfilmentStatus("PARTIALLY_DISPATCHED");
        }

        OffsetDateTime now = OffsetDateTime.now();
        order.setUpdatedAt(now);
        salesOrderRepository.save(order);
        invoiceRepository.save(invoice);

        dispatch.setStatus(DispatchStatus.CONFIRMED);
        dispatch.setConfirmedBy(currentUser);
        dispatch.setConfirmedAt(now);
        dispatch.setUpdatedAt(now);
        Dispatch savedDispatch = dispatchRepository.save(dispatch);

        auditService.log("DISPATCH", savedDispatch.getId(), "DISPATCH_CONFIRMED",
                savedDispatch.getDispatchNumber() + " confirmed for invoice " + invoice.getInvoiceNumber()
                        + " (orderStatus=" + order.getStatus() + ")");
        return DispatchDto.from(dispatchRepository.findDetailedById(savedDispatch.getId()).orElse(savedDispatch));
    }

    @Transactional(readOnly = true)
    public List<DispatchDto> listDispatches() {
        User currentUser = userService.getCurrentUser();
        boolean salesmanOnly = isSalesmanOnly(currentUser);
        return dispatchRepository.findAllDetailed().stream()
                .filter(d -> !salesmanOnly || canSalesmanAccessDispatch(currentUser, d))
                .map(DispatchDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public DispatchDto getDispatch(Long id) {
        Dispatch d = dispatchRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Dispatch not found: " + id));
        User currentUser = userService.getCurrentUser();
        if (isSalesmanOnly(currentUser) && !canSalesmanAccessDispatch(currentUser, d)) {
            throw new AccessDeniedException("Access denied: dispatch belongs to another salesman");
        }
        return DispatchDto.from(d);
    }

    private Invoice resolveLockedInvoice(CreateDispatchStandaloneRequest req) {
        if (req.invoiceId() != null) {
            return invoiceRepository.findWithLockById(req.invoiceId())
                    .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + req.invoiceId()));
        }
        if (req.salesOrderId() != null) {
            Invoice inv = invoiceRepository.findBySalesOrderId(req.salesOrderId())
                    .orElseThrow(() -> new BusinessException(
                            "Sales order must have a generated GST invoice before dispatch: " + req.salesOrderId()));
            return invoiceRepository.findWithLockById(inv.getId()).orElse(inv);
        }
        throw new BusinessException("Either invoiceId or salesOrderId must be provided");
    }

    private SalesOrderItem resolveOrderItem(SalesOrder order, DispatchItemRequest lineReq) {
        if (lineReq.salesOrderItemId() != null) {
            return order.getItems().stream()
                    .filter(i -> i.getId().equals(lineReq.salesOrderItemId()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException("Order item " + lineReq.salesOrderItemId()
                            + " does not belong to order " + order.getOrderNumber()));
        }
        if (lineReq.productId() != null) {
            return order.getItems().stream()
                    .filter(i -> i.getProduct().getId().equals(lineReq.productId())
                            && (lineReq.packSizeId() == null
                            || (i.getPackSize() != null && Objects.equals(i.getPackSize().getId(), lineReq.packSizeId()))))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException("Product " + lineReq.productId()
                            + " is not present on order " + order.getOrderNumber()));
        }
        throw new BusinessException("Dispatch item must specify salesOrderItemId or productId");
    }

    private InvoiceItem findInvoiceItem(Map<Long, InvoiceItem> byOrderItemId, Invoice invoice, SalesOrderItem soi) {
        InvoiceItem match = byOrderItemId.get(soi.getId());
        if (match != null) return match;
        return invoice.getItems().stream()
                .filter(ii -> ii.getProduct().getId().equals(soi.getProduct().getId())
                        && Objects.equals(
                                ii.getPackSize() != null ? ii.getPackSize().getId() : null,
                                soi.getPackSize() != null ? soi.getPackSize().getId() : null))
                .findFirst()
                .orElse(null);
    }

    private DispatchItem buildDispatchItem(
            Dispatch dispatch,
            SalesOrderItem soi,
            InvoiceItem ii,
            BigDecimal quantity
    ) {
        DispatchItem di = new DispatchItem();
        di.setDispatch(dispatch);
        di.setSalesOrderItem(soi);
        di.setInvoiceItem(ii);
        di.setProduct(soi.getProduct());
        di.setPackSize(soi.getPackSize());
        di.setPackLabel(soi.getPackLabel());
        di.setUnitCode(soi.getUnitCode());
        di.setQuantity(quantity);
        return di;
    }

    private boolean isSalesmanOnly(User user) {
        return user.getRoles().stream().allMatch(r -> r.getName() == RoleName.SALESMAN);
    }

    private boolean canSalesmanAccessDispatch(User salesman, Dispatch d) {
        boolean ownsOrder = d.getSalesOrder().getSalesman().getId().equals(salesman.getId());
        boolean assignedCustomer = d.getSalesOrder().getCustomer().getAssignedSalesman() != null
                && d.getSalesOrder().getCustomer().getAssignedSalesman().getId().equals(salesman.getId());
        return ownsOrder || assignedCustomer;
    }

    private String trimOrNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }
}

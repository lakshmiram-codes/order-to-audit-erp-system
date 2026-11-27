package com.factory.orderaudit.sales;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ConflictException;
import com.factory.orderaudit.exception.InsufficientStockException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemRepository;
import com.factory.orderaudit.inventory.InventoryService;
import com.factory.orderaudit.invoice.GstCalculationService;
import com.factory.orderaudit.pricing.PricingService;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductPackSize;
import com.factory.orderaudit.product.ProductPackSizeRepository;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.product.ProductType;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.user.RoleName;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.factory.orderaudit.sales.SalesDtos.*;

@Service
@RequiredArgsConstructor
public class SalesOrderService {

    private final SalesOrderRepository orderRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final ProductPackSizeRepository packSizeRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final PricingService pricingService;
    private final UnitConversionService unitConversionService;
    private final InventoryService inventoryService;
    private final GstCalculationService gstCalculationService;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional
    public SalesOrderDto createOrder(CreateOrderRequest req) {
        User currentUser = userService.getCurrentUser();
        Customer customer = customerRepository.findById(req.customerId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found: " + req.customerId()));
        if (!customer.isActive()) {
            throw new BusinessException("Cannot create order for inactive customer: " + customer.getName());
        }

        boolean isSalesmanOnly = isSalesmanOnly(currentUser);
        if (isSalesmanOnly && (customer.getAssignedSalesman() == null
                || !customer.getAssignedSalesman().getId().equals(currentUser.getId()))) {
            throw new AccessDeniedException("Salesman can only create orders for assigned customers");
        }

        String normalizedKey = (req.idempotencyKey() != null && !req.idempotencyKey().isBlank())
                ? req.idempotencyKey().trim()
                : null;
        if (normalizedKey != null) {
            var ownExisting = orderRepository.findBySalesmanIdAndIdempotencyKey(currentUser.getId(), normalizedKey);
            if (ownExisting.isPresent()) {
                SalesOrder existingOrder = ownExisting.get();
                if (!existingOrder.getCustomer().getId().equals(customer.getId())) {
                    throw new ConflictException("Idempotency key already used for a different customer");
                }
                return toDto(orderRepository.findDetailedById(existingOrder.getId()).orElse(existingOrder));
            }
            if (orderRepository.findByIdempotencyKey(normalizedKey).isPresent()) {
                throw new AccessDeniedException("Access denied: idempotency key belongs to another user");
            }
        }

        LocalDate orderDate = req.orderDate() != null ? req.orderDate() : LocalDate.now();
        if (req.requestedDeliveryDate() != null && req.requestedDeliveryDate().isBefore(orderDate)) {
            throw new BusinessException("Requested delivery date cannot be before order date");
        }

        boolean submit = req.submitImmediately() == null || req.submitImmediately();
        OffsetDateTime now = OffsetDateTime.now();

        SalesOrder order = new SalesOrder();
        order.setOrderNumber("SO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        order.setCustomer(customer);
        order.setSalesman(currentUser);
        order.setOrderDate(orderDate);
        order.setRequestedDeliveryDate(req.requestedDeliveryDate());
        order.setStatus(submit ? OrderStatus.SUBMITTED : OrderStatus.DRAFT);
        order.setNotes(req.notes() != null && !req.notes().isBlank() ? req.notes().trim() : null);
        if (submit) {
            order.setSubmittedBy(currentUser);
            order.setSubmittedAt(now);
        }
        if (normalizedKey != null) {
            order.setIdempotencyKey(normalizedKey);
        }

        // Security rule: never trust frontend-supplied selling price on order creation
        populateOrderItems(order, req.items(), customer, orderDate, false);
        SalesOrder saved = orderRepository.save(order);

        auditService.log("SALES_ORDER", saved.getId(), "ORDER_CREATED",
                saved.getOrderNumber() + " created for " + customer.getName() + " total=" + saved.getEstimatedTotal());
        if (submit) {
            auditService.log("SALES_ORDER", saved.getId(), "ORDER_SUBMITTED",
                    saved.getOrderNumber() + " submitted for approval by " + currentUser.getUsername());
        }
        return toDto(saved);
    }

    @Transactional
    public SalesOrderDto submitOrder(Long orderId) {
        User currentUser = userService.getCurrentUser();
        SalesOrder locked = orderRepository.findWithLockById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        SalesOrder order = orderRepository.findDetailedById(locked.getId()).orElse(locked);

        if (isSalesmanOnly(currentUser) && !order.getSalesman().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Cannot submit another salesman's order");
        }
        if (order.getStatus() != OrderStatus.DRAFT) {
            throw new BusinessException("Only DRAFT orders can be submitted (current status: " + order.getStatus() + ")");
        }
        if (order.getItems().isEmpty()) {
            throw new BusinessException("Cannot submit an order with no line items");
        }
        validateCustomerAndProductsActive(order);

        OffsetDateTime now = OffsetDateTime.now();
        order.setStatus(OrderStatus.SUBMITTED);
        order.setSubmittedBy(currentUser);
        order.setSubmittedAt(now);
        order.setUpdatedAt(now);
        SalesOrder saved = orderRepository.save(order);

        auditService.log("SALES_ORDER", saved.getId(), "ORDER_SUBMITTED",
                saved.getOrderNumber() + " submitted by " + currentUser.getUsername());
        return toDto(saved);
    }

    @Transactional
    public SalesOrderDto updateBeforeApproval(Long orderId, UpdateOrderRequest req) {
        User currentUser = userService.getCurrentUser();
        SalesOrder locked = orderRepository.findWithLockById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        SalesOrder order = orderRepository.findDetailedById(locked.getId()).orElse(locked);

        boolean salesmanOnly = isSalesmanOnly(currentUser);
        if (salesmanOnly) {
            if (!order.getSalesman().getId().equals(currentUser.getId())) {
                throw new AccessDeniedException("Cannot edit another salesman's order");
            }
            if (order.getStatus() != OrderStatus.DRAFT) {
                throw new AccessDeniedException("Salesman can only edit DRAFT orders before submission");
            }
        } else if (order.getStatus() != OrderStatus.DRAFT && order.getStatus() != OrderStatus.SUBMITTED) {
            throw new BusinessException("Approved, invoiced, dispatched, or closed orders cannot be modified (status: "
                    + order.getStatus() + ")");
        }

        if (req.requestedDeliveryDate() != null && req.requestedDeliveryDate().isBefore(order.getOrderDate())) {
            throw new BusinessException("Requested delivery date cannot be before order date");
        }

        order.getItems().clear();
        order.setNotes(req.notes() != null && !req.notes().isBlank() ? req.notes().trim() : null);
        if (req.requestedDeliveryDate() != null) {
            order.setRequestedDeliveryDate(req.requestedDeliveryDate());
        }
        order.setUpdatedAt(OffsetDateTime.now());
        boolean allowAdminPriceOverride = !salesmanOnly && order.getStatus() == OrderStatus.SUBMITTED;
        populateOrderItems(order, req.items(), order.getCustomer(), order.getOrderDate(), allowAdminPriceOverride);

        SalesOrder saved = orderRepository.save(order);
        auditService.log("SALES_ORDER", saved.getId(), "MODIFIED",
                saved.getOrderNumber() + " updated before approval; subtotal=" + saved.getSubtotal());
        return toDto(saved);
    }

    @Transactional
    public SalesOrderDto approveOrder(Long orderId, boolean allowShortage) {
        User admin = userService.getCurrentUser();
        SalesOrder locked = orderRepository.findWithLockById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        SalesOrder order = orderRepository.findDetailedById(locked.getId()).orElse(locked);

        if (order.getStatus() != OrderStatus.SUBMITTED) {
            throw new BusinessException("Order cannot be approved from status: " + order.getStatus());
        }

        validateCustomerAndProductsActive(order);

        List<StockCheckDto> checks = computeStockChecks(order);
        if (!allowShortage) {
            for (StockCheckDto sc : checks) {
                if (!sc.sufficient()) {
                    throw new InsufficientStockException(sc.productName(), sc.availableQty(), sc.requestedQty());
                }
            }
        }

        OffsetDateTime now = OffsetDateTime.now();
        order.setStatus(OrderStatus.APPROVED);
        order.setApprovedBy(admin);
        order.setApprovedAt(now);
        order.setUpdatedAt(now);
        SalesOrder saved = orderRepository.save(order);

        auditService.log("SALES_ORDER", saved.getId(), "ORDER_APPROVED",
                saved.getOrderNumber() + " approved by " + admin.getUsername() + (allowShortage ? " (allowShortage=true)" : ""));
        return toDto(saved);
    }

    @Transactional
    public SalesOrderDto rejectOrder(Long orderId, RejectOrderRequest req) {
        User admin = userService.getCurrentUser();
        SalesOrder locked = orderRepository.findWithLockById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        SalesOrder order = orderRepository.findDetailedById(locked.getId()).orElse(locked);

        if (order.getStatus() != OrderStatus.SUBMITTED && order.getStatus() != OrderStatus.APPROVED) {
            throw new BusinessException("Order cannot be rejected from status: " + order.getStatus());
        }
        OffsetDateTime now = OffsetDateTime.now();
        order.setStatus(OrderStatus.REJECTED);
        order.setRejectionReason(req.reason().trim());
        order.setRejectedBy(admin);
        order.setRejectedAt(now);
        order.setUpdatedAt(now);
        SalesOrder saved = orderRepository.save(order);

        auditService.log("SALES_ORDER", saved.getId(), "ORDER_REJECTED",
                saved.getOrderNumber() + " rejected by " + admin.getUsername() + ": " + req.reason().trim());
        return toDto(saved);
    }

    @Transactional
    public SalesOrderDto cancelOrder(Long orderId, String reason) {
        User currentUser = userService.getCurrentUser();
        SalesOrder locked = orderRepository.findWithLockById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        SalesOrder order = orderRepository.findDetailedById(locked.getId()).orElse(locked);

        if (isSalesmanOnly(currentUser)) {
            if (!order.getSalesman().getId().equals(currentUser.getId()) || order.getStatus() != OrderStatus.DRAFT) {
                throw new AccessDeniedException("Salesman can only cancel own DRAFT orders");
            }
        } else if (order.getStatus() != OrderStatus.DRAFT
                && order.getStatus() != OrderStatus.SUBMITTED
                && order.getStatus() != OrderStatus.APPROVED) {
            throw new BusinessException("Cannot cancel invoiced, dispatched, or closed order (status: " + order.getStatus() + ")");
        }

        OffsetDateTime now = OffsetDateTime.now();
        String cleanReason = (reason != null && !reason.isBlank()) ? reason.trim() : "Order cancelled";
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancelledBy(currentUser);
        order.setCancelledAt(now);
        order.setCancellationReason(cleanReason);
        order.setUpdatedAt(now);
        SalesOrder saved = orderRepository.save(order);

        auditService.log("SALES_ORDER", saved.getId(), "ORDER_CANCELLED",
                saved.getOrderNumber() + " cancelled by " + currentUser.getUsername() + ": " + cleanReason);
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<SalesOrderDto> listOrders(OrderStatus status, LocalDate fromDate, LocalDate toDate) {
        User currentUser = userService.getCurrentUser();
        Long salesmanFilter = isSalesmanOnly(currentUser) ? currentUser.getId() : null;
        return orderRepository.search(salesmanFilter, status, fromDate, toDate).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public SalesOrderDto getOrder(Long id) {
        SalesOrder order = orderRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + id));
        verifyOrderViewAccess(order);
        return toDto(order);
    }

    @Transactional(readOnly = true)
    public OrderAvailabilityDto checkAvailability(Long id) {
        SalesOrder order = orderRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + id));
        verifyOrderViewAccess(order);
        List<StockCheckDto> checks = computeStockChecks(order);
        boolean allSufficient = checks.stream().allMatch(StockCheckDto::sufficient);
        return new OrderAvailabilityDto(order.getId(), order.getOrderNumber(), order.getStatus(), allSufficient, checks);
    }

    private void verifyOrderViewAccess(SalesOrder order) {
        User currentUser = userService.getCurrentUser();
        if (isSalesmanOnly(currentUser) && !order.getSalesman().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Cannot view another salesman's order");
        }
    }

    private boolean isSalesmanOnly(User user) {
        return user.getRoles().stream().allMatch(r -> r.getName() == RoleName.SALESMAN);
    }

    private void validateCustomerAndProductsActive(SalesOrder order) {
        if (!order.getCustomer().isActive()) {
            throw new BusinessException("Customer is inactive: " + order.getCustomer().getName());
        }
        for (SalesOrderItem item : order.getItems()) {
            if (!item.getProduct().isActive() || item.getProduct().getProductType() != ProductType.FINISHED_GOOD) {
                throw new BusinessException("Product is inactive or not a finished good: " + item.getProduct().getName());
            }
            if (item.getPackSize() != null && !item.getPackSize().isActive()) {
                throw new BusinessException("Pack size is inactive: " + item.getPackSize().getPackLabel());
            }
        }
    }

    private void populateOrderItems(
            SalesOrder order,
            List<OrderItemRequest> itemRequests,
            Customer customer,
            LocalDate orderDate,
            boolean allowPriceOverride
    ) {
        boolean interState = gstCalculationService.isInterState(customer);
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal estTax = BigDecimal.ZERO;

        for (OrderItemRequest itemReq : itemRequests) {
            if (itemReq.quantity() == null || itemReq.quantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException("Order item quantity must be greater than zero");
            }

            Product product = productRepository.findById(itemReq.productId())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + itemReq.productId()));
            if (!product.isActive()) {
                throw new BusinessException("Cannot order inactive product: " + product.getName());
            }
            if (product.getProductType() != ProductType.FINISHED_GOOD) {
                throw new BusinessException("Only FINISHED_GOOD products can be ordered: " + product.getName());
            }

            ProductPackSize packSize = null;
            if (itemReq.packSizeId() != null) {
                packSize = packSizeRepository.findById(itemReq.packSizeId())
                        .orElseThrow(() -> new ResourceNotFoundException("Pack size not found: " + itemReq.packSizeId()));
                if (!packSize.getProduct().getId().equals(product.getId())) {
                    throw new BusinessException("Pack size does not belong to product " + product.getName());
                }
                if (!packSize.isActive()) {
                    throw new BusinessException("Cannot order inactive pack size: " + packSize.getPackLabel());
                }
            }

            String requestedUnit = (itemReq.unitCode() != null && !itemReq.unitCode().isBlank())
                    ? itemReq.unitCode().trim().toLowerCase()
                    : product.getUnitCode();

            int cartonsFactor = packSize != null ? packSize.getPacketsPerCarton() : product.getPacketsPerCarton();
            BigDecimal qtyInProductUnit = unitConversionService.convert(
                    itemReq.quantity(), requestedUnit, product.getUnitCode(), cartonsFactor);

            BigDecimal unitPrice;
            if (allowPriceOverride && itemReq.unitPriceOverride() != null) {
                if (itemReq.unitPriceOverride().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BusinessException("Unit price override must be positive");
                }
                unitPrice = itemReq.unitPriceOverride().setScale(2, RoundingMode.HALF_UP);
            } else {
                unitPrice = pricingService.resolveUnitPrice(
                                customer.getId(), product.getId(), packSize != null ? packSize.getId() : null, orderDate)
                        .setScale(2, RoundingMode.HALF_UP);
            }

            BigDecimal lineSubtotal = qtyInProductUnit.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
            var tax = gstCalculationService.calculateLine(lineSubtotal, product.getGstRate(), interState);

            SalesOrderItem soi = new SalesOrderItem();
            soi.setSalesOrder(order);
            soi.setProduct(product);
            soi.setPackSize(packSize);
            soi.setPackLabel(packSize != null ? packSize.getPackLabel() : null);
            soi.setQuantity(qtyInProductUnit);
            soi.setDispatchedQuantity(BigDecimal.ZERO);
            soi.setUnitCode(product.getUnitCode());
            soi.setUnitPrice(unitPrice);
            soi.setDiscountAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            soi.setGstRate(product.getGstRate());
            soi.setLineSubtotal(lineSubtotal);
            order.getItems().add(soi);

            subtotal = subtotal.add(lineSubtotal);
            estTax = estTax.add(tax.totalTax());
        }

        order.setSubtotal(subtotal.setScale(2, RoundingMode.HALF_UP));
        order.setEstimatedTax(estTax.setScale(2, RoundingMode.HALF_UP));
        order.setEstimatedTotal(subtotal.add(estTax).setScale(2, RoundingMode.HALF_UP));
    }

    private List<StockCheckDto> computeStockChecks(SalesOrder order) {
        // Aggregate quantities by finished-goods inventory bucket (product + pack size)
        // so split/duplicate order lines cannot bypass total stock availability checks.
        record AggregatedStockDemand(Long productId, Long packSizeId, String label, BigDecimal requestedTotal) {}

        Map<String, AggregatedStockDemand> demandByKey = new LinkedHashMap<>();
        for (SalesOrderItem item : order.getItems()) {
            Long productId = item.getProduct().getId();
            Long packSizeId = item.getPackSize() != null ? item.getPackSize().getId() : null;
            Long fgInventoryId = inventoryItemRepository.resolveFinishedGoodItem(productId, packSizeId)
                    .map(InventoryItem::getId)
                    .orElse(null);
            String key = fgInventoryId != null
                    ? "FG:" + fgInventoryId
                    : "P:" + productId + ":PS:" + (packSizeId != null ? packSizeId : "DEFAULT");

            String label = item.getProduct().getName() + (item.getPackLabel() != null ? " (" + item.getPackLabel() + ")" : "");
            BigDecimal lineRemaining = item.getRemainingQuantity();
            demandByKey.merge(
                    key,
                    new AggregatedStockDemand(productId, packSizeId, label, lineRemaining),
                    (prev, next) -> new AggregatedStockDemand(
                            prev.productId(),
                            prev.packSizeId(),
                            prev.label(),
                            prev.requestedTotal().add(next.requestedTotal())
                    )
            );
        }

        List<StockCheckDto> checks = new ArrayList<>(demandByKey.size());
        for (AggregatedStockDemand demand : demandByKey.values()) {
            BigDecimal available = inventoryService.getAvailableStockForPackSize(demand.productId(), demand.packSizeId());
            BigDecimal requested = demand.requestedTotal();
            boolean sufficient = available.compareTo(requested) >= 0;
            BigDecimal shortage = sufficient ? BigDecimal.ZERO : requested.subtract(available);
            checks.add(new StockCheckDto(
                    demand.productId(),
                    demand.packSizeId(),
                    demand.label(),
                    requested,
                    available,
                    shortage,
                    sufficient
            ));
        }
        return checks;
    }

    private SalesOrderDto toDto(SalesOrder order) {
        List<StockCheckDto> checks = computeStockChecks(order);
        boolean allSufficient = checks.stream().allMatch(StockCheckDto::sufficient);
        String gstType = gstCalculationService.resolveSupplyTypeLabel(order.getCustomer());

        return new SalesOrderDto(
                order.getId(),
                order.getOrderNumber(),
                order.getCustomer().getId(),
                order.getCustomer().getName(),
                order.getCustomer().getState(),
                order.getCustomer().getStateCode(),
                order.getCustomer().getGstin(),
                order.getSalesman().getId(),
                order.getSalesman().getFullName(),
                order.getOrderDate(),
                order.getRequestedDeliveryDate(),
                order.getStatus(),
                order.getSubtotal(),
                order.getEstimatedTax(),
                order.getEstimatedTotal(),
                gstType,
                allSufficient,
                checks,
                order.getRejectionReason(),
                order.getNotes(),
                order.getApprovedBy() != null ? order.getApprovedBy().getFullName() : null,
                order.getApprovedAt(),
                order.getSubmittedAt(),
                order.getRejectedAt(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                order.getItems().stream().map(SalesOrderItemDto::from).toList()
        );
    }
}

package com.factory.orderaudit.sales;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.config.AppProperties;
import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.InsufficientStockException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.InventoryService;
import com.factory.orderaudit.pricing.PricingService;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductPackSize;
import com.factory.orderaudit.product.ProductPackSizeRepository;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.user.RoleName;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.factory.orderaudit.sales.SalesDtos.*;

@Service
@RequiredArgsConstructor
public class SalesOrderService {

    private final SalesOrderRepository orderRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final ProductPackSizeRepository packSizeRepository;
    private final PricingService pricingService;
    private final UnitConversionService unitConversionService;
    private final InventoryService inventoryService;
    private final UserService userService;
    private final AuditService auditService;
    private final AppProperties appProperties;

    @Transactional
    public SalesOrderDto createOrder(CreateOrderRequest req) {
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            var existing = orderRepository.findByIdempotencyKey(req.idempotencyKey().trim());
            if (existing.isPresent()) {
                return toDto(orderRepository.findDetailedById(existing.get().getId()).orElse(existing.get()));
            }
        }

        User currentUser = userService.getCurrentUser();
        Customer customer = customerRepository.findById(req.customerId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found: " + req.customerId()));
        if (!customer.isActive()) {
            throw new BusinessException("Cannot create order for inactive customer: " + customer.getName());
        }

        boolean isSalesmanOnly = currentUser.getRoles().stream().allMatch(r -> r.getName() == RoleName.SALESMAN);
        if (isSalesmanOnly && (customer.getAssignedSalesman() == null
                || !customer.getAssignedSalesman().getId().equals(currentUser.getId()))) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Salesman can only create orders for assigned customers");
        }

        LocalDate orderDate = req.orderDate() != null ? req.orderDate() : LocalDate.now();

        SalesOrder order = new SalesOrder();
        order.setOrderNumber("SO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        order.setCustomer(customer);
        order.setSalesman(currentUser);
        order.setOrderDate(orderDate);
        order.setStatus(OrderStatus.SUBMITTED);
        order.setNotes(req.notes());
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            order.setIdempotencyKey(req.idempotencyKey().trim());
        }

        populateOrderItems(order, req.items(), customer.getId(), orderDate, false);
        SalesOrder saved = orderRepository.save(order);

        auditService.log("SALES_ORDER", saved.getId(), "SUBMITTED",
                saved.getOrderNumber() + " for " + customer.getName() + " total=" + saved.getEstimatedTotal());
        return toDto(saved);
    }

    @Transactional
    public SalesOrderDto updateBeforeApproval(Long orderId, UpdateOrderRequest req) {
        SalesOrder order = orderRepository.findDetailedById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        if (order.getStatus() != OrderStatus.SUBMITTED) {
            throw new BusinessException("Only SUBMITTED orders can be modified");
        }
        order.getItems().clear();
        order.setNotes(req.notes());
        order.setUpdatedAt(OffsetDateTime.now());
        populateOrderItems(order, req.items(), order.getCustomer().getId(), order.getOrderDate(), true);

        SalesOrder saved = orderRepository.save(order);
        auditService.log("SALES_ORDER", saved.getId(), "MODIFIED",
                saved.getOrderNumber() + " updated before approval; subtotal=" + saved.getSubtotal());
        return toDto(saved);
    }

    @Transactional
    public SalesOrderDto approveOrder(Long orderId, boolean allowShortage) {
        User admin = userService.getCurrentUser();
        SalesOrder order = orderRepository.findDetailedById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        if (order.getStatus() != OrderStatus.SUBMITTED) {
            throw new BusinessException("Order cannot be approved from status: " + order.getStatus());
        }

        List<StockCheckDto> checks = computeStockChecks(order);
        if (!allowShortage) {
            for (StockCheckDto sc : checks) {
                if (!sc.sufficient()) {
                    throw new InsufficientStockException(sc.productName(), sc.availableQty(), sc.requestedQty());
                }
            }
        }

        order.setStatus(OrderStatus.APPROVED);
        order.setApprovedBy(admin);
        order.setApprovedAt(OffsetDateTime.now());
        order.setUpdatedAt(OffsetDateTime.now());
        SalesOrder saved = orderRepository.save(order);

        auditService.log("SALES_ORDER", saved.getId(), "APPROVED",
                saved.getOrderNumber() + " approved by " + admin.getUsername());
        return toDto(saved);
    }

    @Transactional
    public SalesOrderDto rejectOrder(Long orderId, RejectOrderRequest req) {
        User admin = userService.getCurrentUser();
        SalesOrder order = orderRepository.findDetailedById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        if (order.getStatus() != OrderStatus.SUBMITTED && order.getStatus() != OrderStatus.APPROVED) {
            throw new BusinessException("Order cannot be rejected from status: " + order.getStatus());
        }
        order.setStatus(OrderStatus.REJECTED);
        order.setRejectionReason(req.reason().trim());
        order.setUpdatedAt(OffsetDateTime.now());
        SalesOrder saved = orderRepository.save(order);

        auditService.log("SALES_ORDER", saved.getId(), "REJECTED",
                saved.getOrderNumber() + " rejected: " + req.reason());
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<SalesOrderDto> listOrders(OrderStatus status, LocalDate fromDate, LocalDate toDate) {
        User currentUser = userService.getCurrentUser();
        boolean isSalesmanOnly = currentUser.getRoles().stream().allMatch(r -> r.getName() == RoleName.SALESMAN);
        Long salesmanFilter = isSalesmanOnly ? currentUser.getId() : null;
        return orderRepository.search(salesmanFilter, status, fromDate, toDate).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public SalesOrderDto getOrder(Long id) {
        SalesOrder order = orderRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + id));
        User currentUser = userService.getCurrentUser();
        boolean isSalesmanOnly = currentUser.getRoles().stream().allMatch(r -> r.getName() == RoleName.SALESMAN);
        if (isSalesmanOnly && !order.getSalesman().getId().equals(currentUser.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Cannot view another salesman's order");
        }
        return toDto(order);
    }

    private void populateOrderItems(
            SalesOrder order,
            List<OrderItemRequest> itemRequests,
            Long customerId,
            LocalDate orderDate,
            boolean allowPriceOverride
    ) {
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal estTax = BigDecimal.ZERO;

        for (OrderItemRequest itemReq : itemRequests) {
            Product product = productRepository.findById(itemReq.productId())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + itemReq.productId()));
            if (!product.isActive()) {
                throw new BusinessException("Cannot order inactive product: " + product.getName());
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
                unitPrice = itemReq.unitPriceOverride().setScale(2, RoundingMode.HALF_UP);
            } else {
                unitPrice = pricingService.resolveUnitPrice(
                        customerId, product.getId(), packSize != null ? packSize.getId() : null, orderDate);
            }

            BigDecimal lineSubtotal = qtyInProductUnit.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
            BigDecimal lineTax = lineSubtotal.multiply(product.getGstRate())
                    .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

            SalesOrderItem soi = new SalesOrderItem();
            soi.setSalesOrder(order);
            soi.setProduct(product);
            soi.setPackSize(packSize);
            soi.setPackLabel(packSize != null ? packSize.getPackLabel() : null);
            soi.setQuantity(qtyInProductUnit);
            soi.setUnitCode(product.getUnitCode());
            soi.setUnitPrice(unitPrice);
            soi.setLineSubtotal(lineSubtotal);
            order.getItems().add(soi);

            subtotal = subtotal.add(lineSubtotal);
            estTax = estTax.add(lineTax);
        }

        order.setSubtotal(subtotal.setScale(2, RoundingMode.HALF_UP));
        order.setEstimatedTax(estTax.setScale(2, RoundingMode.HALF_UP));
        order.setEstimatedTotal(subtotal.add(estTax).setScale(2, RoundingMode.HALF_UP));
    }

    private List<StockCheckDto> computeStockChecks(SalesOrder order) {
        List<StockCheckDto> checks = new ArrayList<>();
        for (SalesOrderItem item : order.getItems()) {
            Long packSizeId = item.getPackSize() != null ? item.getPackSize().getId() : null;
            BigDecimal available = inventoryService.getAvailableStockForPackSize(item.getProduct().getId(), packSizeId);
            BigDecimal requested = item.getQuantity();
            boolean sufficient = available.compareTo(requested) >= 0;
            BigDecimal shortage = sufficient ? BigDecimal.ZERO : requested.subtract(available);
            String label = item.getProduct().getName() + (item.getPackLabel() != null ? " (" + item.getPackLabel() + ")" : "");
            checks.add(new StockCheckDto(
                    item.getProduct().getId(),
                    packSizeId,
                    label,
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
        boolean interState = !order.getCustomer().getStateCode()
                .equalsIgnoreCase(appProperties.getFactory().getStateCode());
        String gstType = interState ? "IGST" : "CGST + SGST";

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
                order.getStatus(),
                order.getSubtotal(),
                order.getEstimatedTax(),
                order.getEstimatedTotal(),
                gstType,
                allSufficient,
                checks,
                order.getRejectionReason(),
                order.getNotes(),
                order.getCreatedAt(),
                order.getItems().stream().map(SalesOrderItemDto::from).toList()
        );
    }
}

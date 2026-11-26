package com.factory.orderaudit.invoice;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.config.AppProperties;
import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ConflictException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemRepository;
import com.factory.orderaudit.inventory.InventoryService;
import com.factory.orderaudit.inventory.StockTransactionType;
import com.factory.orderaudit.sales.OrderStatus;
import com.factory.orderaudit.sales.SalesOrder;
import com.factory.orderaudit.sales.SalesOrderItem;
import com.factory.orderaudit.sales.SalesOrderRepository;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.factory.orderaudit.invoice.InvoiceDtos.*;

@Service
@RequiredArgsConstructor
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final InvoiceSequenceService invoiceSequenceService;
    private final CreditNoteRepository creditNoteRepository;
    private final DispatchRepository dispatchRepository;
    private final SalesOrderRepository salesOrderRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryService inventoryService;
    private final InvoicePdfService invoicePdfService;
    private final UserService userService;
    private final AuditService auditService;
    private final AppProperties appProperties;

    @Transactional
    public InvoiceDto createInvoiceForOrder(CreateInvoiceRequest req) {
        User currentUser = userService.getCurrentUser();
        SalesOrder order = salesOrderRepository.findDetailedById(req.salesOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Sales order not found: " + req.salesOrderId()));

        Optional<Invoice> existing = invoiceRepository.findBySalesOrderId(order.getId());
        if (existing.isPresent()) {
            throw new ConflictException("Invoice already exists for order " + order.getOrderNumber()
                    + ": " + existing.get().getInvoiceNumber());
        }

        if (order.getStatus() != OrderStatus.APPROVED) {
            throw new BusinessException("Only APPROVED orders can be invoiced. Current status: " + order.getStatus());
        }

        LocalDate invDate = req.invoiceDate() != null ? req.invoiceDate() : LocalDate.now();
        String fy = resolveFinancialYear(invDate);
        long seq = invoiceSequenceService.nextSequence(fy);
        String invoiceNumber = String.format("INV/%s/%04d", fy, seq);

        Customer customer = order.getCustomer();
        String sellerStateCode = appProperties.getFactory().getStateCode();
        boolean interState = !customer.getStateCode().equalsIgnoreCase(sellerStateCode);

        Invoice invoice = new Invoice();
        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setFinancialYear(fy);
        invoice.setInvoiceDate(invDate);
        invoice.setSalesOrder(order);
        invoice.setCustomer(customer);
        invoice.setSellerGstin(appProperties.getFactory().getGstin());
        invoice.setSellerState(appProperties.getFactory().getState());
        invoice.setSellerStateCode(sellerStateCode);
        invoice.setCustomerGstin(customer.getGstin());
        invoice.setPlaceOfSupply(customer.getState());
        invoice.setPlaceOfSupplyCode(customer.getStateCode());
        invoice.setInterState(interState);
        invoice.setStatus(InvoiceStatus.POSTED);
        invoice.setCreatedBy(currentUser);

        BigDecimal taxableTotal = BigDecimal.ZERO;
        BigDecimal cgstTotal = BigDecimal.ZERO;
        BigDecimal sgstTotal = BigDecimal.ZERO;
        BigDecimal igstTotal = BigDecimal.ZERO;

        for (SalesOrderItem soi : order.getItems()) {
            BigDecimal taxable = soi.getQuantity().multiply(soi.getUnitPrice()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal gstRate = soi.getProduct().getGstRate();
            BigDecimal cgst = BigDecimal.ZERO;
            BigDecimal sgst = BigDecimal.ZERO;
            BigDecimal igst = BigDecimal.ZERO;

            if (interState) {
                igst = taxable.multiply(gstRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            } else {
                BigDecimal halfRate = gstRate.divide(new BigDecimal("2"), 4, RoundingMode.HALF_UP);
                cgst = taxable.multiply(halfRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
                sgst = taxable.multiply(halfRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            }
            BigDecimal lineTotal = taxable.add(cgst).add(sgst).add(igst).setScale(2, RoundingMode.HALF_UP);

            InvoiceItem ii = new InvoiceItem();
            ii.setInvoice(invoice);
            ii.setProduct(soi.getProduct());
            ii.setPackSize(soi.getPackSize());
            ii.setHsnCode(soi.getProduct().getHsnCode());
            String desc = soi.getProduct().getName();
            if (soi.getPackLabel() != null && !desc.contains(soi.getPackLabel())) {
                desc = desc + " (" + soi.getPackLabel() + ")";
            }
            ii.setDescription(desc);
            ii.setQuantity(soi.getQuantity());
            ii.setUnitCode(soi.getUnitCode());
            ii.setUnitPrice(soi.getUnitPrice());
            ii.setTaxableValue(taxable);
            ii.setGstRate(gstRate);
            ii.setCgstAmount(cgst);
            ii.setSgstAmount(sgst);
            ii.setIgstAmount(igst);
            ii.setLineTotal(lineTotal);
            invoice.getItems().add(ii);

            taxableTotal = taxableTotal.add(taxable);
            cgstTotal = cgstTotal.add(cgst);
            sgstTotal = sgstTotal.add(sgst);
            igstTotal = igstTotal.add(igst);
        }

        invoice.setTaxableTotal(taxableTotal.setScale(2, RoundingMode.HALF_UP));
        invoice.setCgstTotal(cgstTotal.setScale(2, RoundingMode.HALF_UP));
        invoice.setSgstTotal(sgstTotal.setScale(2, RoundingMode.HALF_UP));
        invoice.setIgstTotal(igstTotal.setScale(2, RoundingMode.HALF_UP));
        invoice.setGrandTotal(taxableTotal.add(cgstTotal).add(sgstTotal).add(igstTotal).setScale(2, RoundingMode.HALF_UP));

        Invoice saved = invoiceRepository.save(invoice);
        order.setStatus(OrderStatus.INVOICED);
        salesOrderRepository.save(order);

        auditService.log("INVOICE", saved.getId(), "CREATED",
                saved.getInvoiceNumber() + " for " + customer.getName() + " total=" + saved.getGrandTotal());
        return toDto(saved);
    }

    @Transactional
    public DispatchDto dispatchInvoice(Long invoiceId, CreateDispatchRequest req) {
        User currentUser = userService.getCurrentUser();
        Invoice invoice = invoiceRepository.findDetailedById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invoiceId));

        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessException("Cannot dispatch a cancelled invoice");
        }
        if (dispatchRepository.existsByInvoiceId(invoiceId)) {
            throw new ConflictException("Invoice " + invoice.getInvoiceNumber() + " is already dispatched");
        }

        SalesOrder order = invoice.getSalesOrder();
        if (order.getStatus() == OrderStatus.DISPATCHED) {
            throw new ConflictException("Order " + order.getOrderNumber() + " is already dispatched");
        }

        LocalDate dispatchDate = (req != null && req.dispatchDate() != null) ? req.dispatchDate() : LocalDate.now();
        String dispatchNumber = "DSP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        Dispatch dispatch = new Dispatch();
        dispatch.setDispatchNumber(dispatchNumber);
        dispatch.setSalesOrder(order);
        dispatch.setInvoice(invoice);
        dispatch.setDispatchDate(dispatchDate);
        dispatch.setVehicleNumber(req != null ? req.vehicleNumber() : null);
        dispatch.setTransporterName(req != null ? req.transporterName() : null);
        dispatch.setRemarks(req != null ? req.remarks() : null);
        dispatch.setDispatchedBy(currentUser);
        Dispatch savedDispatch = dispatchRepository.save(dispatch);

        for (InvoiceItem item : invoice.getItems()) {
            Long packSizeId = item.getPackSize() != null ? item.getPackSize().getId() : null;
            InventoryItem fgItem = inventoryItemRepository.resolveFinishedGoodItem(item.getProduct().getId(), packSizeId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Finished goods inventory item missing for product: " + item.getProduct().getName()));
            inventoryService.consumeStock(
                    fgItem.getId(),
                    item.getQuantity(),
                    item.getUnitCode(),
                    StockTransactionType.DISPATCH,
                    "INVOICE_DISPATCH",
                    savedDispatch.getId(),
                    invoice.getInvoiceNumber(),
                    dispatchDate,
                    currentUser,
                    "Dispatched against " + invoice.getInvoiceNumber() + " (" + dispatchNumber + ")"
            );
        }

        order.setStatus(OrderStatus.DISPATCHED);
        salesOrderRepository.save(order);

        auditService.log("DISPATCH", savedDispatch.getId(), "DISPATCHED",
                dispatchNumber + " for invoice " + invoice.getInvoiceNumber());
        return DispatchDto.from(savedDispatch);
    }

    @Transactional
    public InvoiceDto cancelWithCreditNote(Long invoiceId, CreateCreditNoteRequest req) {
        User currentUser = userService.getCurrentUser();
        Invoice invoice = invoiceRepository.findDetailedById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invoiceId));

        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessException("Invoice is already cancelled");
        }
        BigDecimal remainingCreditable = invoice.getGrandTotal().subtract(invoice.getCreditNoteAmount());
        if (req.amount().compareTo(remainingCreditable) > 0) {
            throw new BusinessException("Credit note amount exceeds invoice total");
        }

        String cnNumber = "CN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        CreditNote cn = new CreditNote();
        cn.setCreditNoteNumber(cnNumber);
        cn.setInvoice(invoice);
        cn.setCreditDate(req.creditDate() != null ? req.creditDate() : LocalDate.now());
        cn.setAmount(req.amount().setScale(2, RoundingMode.HALF_UP));
        cn.setReason(req.reason().trim());
        cn.setCreatedBy(currentUser);
        creditNoteRepository.save(cn);

        invoice.setCreditNoteAmount(invoice.getCreditNoteAmount().add(cn.getAmount()).setScale(2, RoundingMode.HALF_UP));
        if (invoice.getCreditNoteAmount().compareTo(invoice.getGrandTotal()) >= 0) {
            invoice.setStatus(InvoiceStatus.CANCELLED);
        }
        Invoice saved = invoiceRepository.save(invoice);

        auditService.log("INVOICE", saved.getId(), "CREDIT_NOTE_ISSUED",
                cnNumber + " ₹" + cn.getAmount() + " against " + saved.getInvoiceNumber() + " reason: " + req.reason());
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<InvoiceDto> list(Long customerId, LocalDate fromDate, LocalDate toDate) {
        User currentUser = userService.getCurrentUser();
        boolean isSalesmanOnly = isSalesmanOnly(currentUser);
        return invoiceRepository.search(customerId, fromDate, toDate).stream()
                .filter(inv -> !isSalesmanOnly || canSalesmanAccessInvoice(currentUser, inv))
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public InvoiceDto get(Long id) {
        Invoice inv = invoiceRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + id));
        verifyInvoiceAccess(inv);
        return toDto(inv);
    }

    @Transactional(readOnly = true)
    public byte[] generatePdf(Long id) {
        Invoice inv = invoiceRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + id));
        verifyInvoiceAccess(inv);
        return invoicePdfService.generateInvoicePdf(inv);
    }

    private boolean isSalesmanOnly(User user) {
        return user.getRoles().stream()
                .allMatch(r -> r.getName() == com.factory.orderaudit.user.RoleName.SALESMAN);
    }

    private boolean canSalesmanAccessInvoice(User salesman, Invoice inv) {
        boolean ownsOrder = inv.getSalesOrder().getSalesman().getId().equals(salesman.getId());
        boolean assignedCustomer = inv.getCustomer().getAssignedSalesman() != null
                && inv.getCustomer().getAssignedSalesman().getId().equals(salesman.getId());
        return ownsOrder || assignedCustomer;
    }

    private void verifyInvoiceAccess(Invoice inv) {
        User currentUser = userService.getCurrentUser();
        if (isSalesmanOnly(currentUser) && !canSalesmanAccessInvoice(currentUser, inv)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Access denied: invoice belongs to another salesman or unassigned customer");
        }
    }

    public String resolveFinancialYear(LocalDate date) {
        int year = date.getYear();
        int startYear = (date.getMonthValue() >= 4) ? year : year - 1;
        int endYearShort = (startYear + 1) % 100;
        return String.format("%d-%02d", startYear, endYearShort);
    }

    private InvoiceDto toDto(Invoice inv) {
        DispatchDto dispatchDto = dispatchRepository.findByInvoiceId(inv.getId())
                .map(DispatchDto::from)
                .orElse(null);

        return new InvoiceDto(
                inv.getId(),
                inv.getInvoiceNumber(),
                inv.getFinancialYear(),
                inv.getInvoiceDate(),
                inv.getSalesOrder().getId(),
                inv.getSalesOrder().getOrderNumber(),
                inv.getCustomer().getId(),
                inv.getCustomer().getName(),
                inv.getCustomerGstin(),
                inv.getSellerGstin(),
                inv.getSellerState(),
                inv.getPlaceOfSupply(),
                inv.isInterState(),
                inv.getTaxableTotal(),
                inv.getCgstTotal(),
                inv.getSgstTotal(),
                inv.getIgstTotal(),
                inv.getGrandTotal(),
                inv.getAllocatedAmount(),
                inv.getCreditNoteAmount(),
                inv.getOutstandingAmount(),
                inv.getStatus(),
                dispatchDto != null,
                dispatchDto,
                inv.getItems().stream().map(InvoiceItemDto::from).toList()
        );
    }
}

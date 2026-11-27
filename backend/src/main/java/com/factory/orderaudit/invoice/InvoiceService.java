package com.factory.orderaudit.invoice;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.config.AppProperties;
import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ConflictException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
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
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
    private final DispatchService dispatchService;
    private final SalesOrderRepository salesOrderRepository;
    private final GstCalculationService gstCalculationService;
    private final InvoicePdfService invoicePdfService;
    private final UserService userService;
    private final AuditService auditService;
    private final AppProperties appProperties;

    @Transactional
    public InvoiceDto createInvoiceForOrder(CreateInvoiceRequest req) {
        User currentUser = userService.getCurrentUser();
        SalesOrder lockedOrder = salesOrderRepository.findWithLockById(req.salesOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Sales order not found: " + req.salesOrderId()));

        Optional<Invoice> existing = invoiceRepository.findBySalesOrderId(lockedOrder.getId());
        if (existing.isPresent()) {
            throw new ConflictException("Invoice already exists for order " + lockedOrder.getOrderNumber()
                    + ": " + existing.get().getInvoiceNumber());
        }

        if (lockedOrder.getStatus() != OrderStatus.APPROVED) {
            throw new BusinessException("Only APPROVED orders can be invoiced. Current status: " + lockedOrder.getStatus());
        }

        SalesOrder order = salesOrderRepository.findDetailedById(lockedOrder.getId()).orElse(lockedOrder);
        LocalDate invDate = req.invoiceDate() != null ? req.invoiceDate() : LocalDate.now();
        Customer customer = order.getCustomer();
        LocalDate dueDate = req.dueDate() != null
                ? req.dueDate()
                : calculateDueDate(invDate, customer.getPaymentTerms());
        if (dueDate.isBefore(invDate)) {
            throw new BusinessException("Invoice due date (" + dueDate + ") cannot be before invoice date (" + invDate + ")");
        }
        String fy = resolveFinancialYear(invDate);
        long seq = invoiceSequenceService.nextSequence(fy);
        String invoiceNumber = String.format("INV/%s/%04d", fy, seq);

        String sellerStateCode = gstCalculationService.requireFactoryStateCode();
        boolean interState = gstCalculationService.isInterState(customer);

        Invoice invoice = new Invoice();
        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setFinancialYear(fy);
        invoice.setInvoiceDate(invDate);
        invoice.setDueDate(dueDate);
        invoice.setSalesOrder(order);
        invoice.setCustomer(customer);
        invoice.setSellerName(appProperties.getFactory().getName());
        invoice.setSellerAddress(appProperties.getFactory().getAddress());
        invoice.setSellerGstin(appProperties.getFactory().getGstin());
        invoice.setSellerState(appProperties.getFactory().getState());
        invoice.setSellerStateCode(sellerStateCode);
        invoice.setCustomerName(customer.getName());
        invoice.setCustomerBillingAddress(formatBillingAddress(customer));
        invoice.setCustomerGstin(customer.getGstin());
        invoice.setPlaceOfSupply(customer.getState());
        invoice.setPlaceOfSupplyCode(customer.getStateCode());
        invoice.setInterState(interState);
        invoice.setTermsAndConditions(appProperties.getFactory().getTermsAndConditions());
        invoice.setStatus(InvoiceStatus.POSTED);
        invoice.setFulfilmentStatus("PENDING_DISPATCH");
        invoice.setCreatedBy(currentUser);

        BigDecimal taxableTotal = BigDecimal.ZERO;
        BigDecimal cgstTotal = BigDecimal.ZERO;
        BigDecimal sgstTotal = BigDecimal.ZERO;
        BigDecimal igstTotal = BigDecimal.ZERO;

        for (SalesOrderItem soi : order.getItems()) {
            BigDecimal taxable = soi.getQuantity().multiply(soi.getUnitPrice()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal gstRate = soi.getGstRate() != null ? soi.getGstRate() : soi.getProduct().getGstRate();
            var tax = gstCalculationService.calculateLine(taxable, gstRate, interState);

            InvoiceItem ii = new InvoiceItem();
            ii.setInvoice(invoice);
            ii.setSalesOrderItemId(soi.getId());
            ii.setProduct(soi.getProduct());
            ii.setPackSize(soi.getPackSize());
            ii.setPackLabel(soi.getPackLabel());
            ii.setHsnCode(soi.getProduct().getHsnCode());
            String desc = soi.getProduct().getName();
            if (soi.getPackLabel() != null && !desc.contains(soi.getPackLabel())) {
                desc = desc + " (" + soi.getPackLabel() + ")";
            }
            ii.setDescription(desc);
            ii.setQuantity(soi.getQuantity());
            ii.setUnitCode(soi.getUnitCode());
            ii.setUnitPrice(soi.getUnitPrice());
            ii.setTaxableValue(tax.taxableValue());
            ii.setGstRate(tax.gstRate());
            ii.setCgstAmount(tax.cgstAmount());
            ii.setSgstAmount(tax.sgstAmount());
            ii.setIgstAmount(tax.igstAmount());
            ii.setLineTotal(tax.lineTotal());
            invoice.getItems().add(ii);

            taxableTotal = taxableTotal.add(tax.taxableValue());
            cgstTotal = cgstTotal.add(tax.cgstAmount());
            sgstTotal = sgstTotal.add(tax.sgstAmount());
            igstTotal = igstTotal.add(tax.igstAmount());
        }

        invoice.setTaxableTotal(taxableTotal.setScale(2, RoundingMode.HALF_UP));
        invoice.setCgstTotal(cgstTotal.setScale(2, RoundingMode.HALF_UP));
        invoice.setSgstTotal(sgstTotal.setScale(2, RoundingMode.HALF_UP));
        invoice.setIgstTotal(igstTotal.setScale(2, RoundingMode.HALF_UP));
        invoice.setGrandTotal(taxableTotal.add(cgstTotal).add(sgstTotal).add(igstTotal).setScale(2, RoundingMode.HALF_UP));

        Invoice saved = invoiceRepository.save(invoice);
        order.setStatus(OrderStatus.INVOICED);
        salesOrderRepository.save(order);

        auditService.log("INVOICE", saved.getId(), "INVOICE_GENERATED",
                saved.getInvoiceNumber() + " for " + customer.getName() + " total=" + saved.getGrandTotal()
                        + " supply=" + (interState ? "IGST" : "CGST+SGST"));
        return toDto(saved);
    }

    @Transactional
    public DispatchDto dispatchInvoice(Long invoiceId, CreateDispatchRequest req) {
        return dispatchService.createAndConfirmFullDispatchForInvoice(invoiceId, req);
    }

    /**
     * Issues a partial or full credit note against a posted invoice.
     *
     * <p>Safe business rule when goods have already been dispatched:
     * <ul>
     *   <li>Partial and full credit notes act strictly as financial reversals/adjustments and NEVER silently
     *       restore finished-goods inventory without a dedicated physical goods-return workflow.</li>
     *   <li>Confirmed dispatch history, stock ledger DISPATCH entries, and invoice/order fulfilment status
     *       ({@code DISPATCHED} / {@code PARTIALLY_DISPATCHED}) remain intact.</li>
     *   <li>A full credit note marks {@code invoice.status = CANCELLED} (and blocks any remaining undispatched
     *       items from being dispatched), while only pre-dispatch full cancellations mark
     *       {@code invoice.fulfilmentStatus = "CANCELLED"} and {@code salesOrder.status = CANCELLED}.</li>
     * </ul>
     */
    @Transactional
    public InvoiceDto cancelWithCreditNote(Long invoiceId, CreateCreditNoteRequest req) {
        User currentUser = userService.getCurrentUser();
        Invoice locked = invoiceRepository.findWithLockById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invoiceId));
        Invoice invoice = invoiceRepository.findDetailedById(locked.getId()).orElse(locked);
        SalesOrder lockedOrder = salesOrderRepository.findWithLockById(invoice.getSalesOrder().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Sales order not found for invoice"));

        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessException("Invoice is already cancelled");
        }
        BigDecimal remainingCreditable = invoice.getGrandTotal()
                .subtract(invoice.getCreditNoteAmount())
                .setScale(2, RoundingMode.HALF_UP);
        if (req.amount().compareTo(remainingCreditable) > 0) {
            throw new BusinessException("Credit note amount exceeds remaining invoice value (" + remainingCreditable + ")");
        }

        boolean hasConfirmedDispatch = dispatchRepository.existsByInvoiceIdAndStatus(
                invoice.getId(), DispatchStatus.CONFIRMED);

        BigDecimal cnAmount = req.amount().setScale(2, RoundingMode.HALF_UP);
        List<CreditNote> existingNotes = creditNoteRepository.findByInvoiceIdOrderByCreditDateDescIdDesc(invoice.getId());
        BigDecimal usedTaxable = existingNotes.stream().map(CreditNote::getTaxableAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal usedCgst = existingNotes.stream().map(CreditNote::getCgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal usedSgst = existingNotes.stream().map(CreditNote::getSgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal usedIgst = existingNotes.stream().map(CreditNote::getIgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal remTaxable = invoice.getTaxableTotal().subtract(usedTaxable).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal remCgst = invoice.getCgstTotal().subtract(usedCgst).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal remSgst = invoice.getSgstTotal().subtract(usedSgst).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal remIgst = invoice.getIgstTotal().subtract(usedIgst).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        BigDecimal cnCgst;
        BigDecimal cnSgst;
        BigDecimal cnIgst;
        BigDecimal cnTaxable;

        if (cnAmount.compareTo(remainingCreditable) == 0) {
            cnCgst = invoice.isInterState() ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : remCgst;
            cnSgst = invoice.isInterState() ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : remSgst;
            cnIgst = invoice.isInterState() ? remIgst : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            cnTaxable = cnAmount.subtract(cnCgst).subtract(cnSgst).subtract(cnIgst).setScale(2, RoundingMode.HALF_UP);
        } else {
            BigDecimal invGrand = invoice.getGrandTotal();
            if (invoice.isInterState()) {
                cnCgst = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                cnSgst = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                cnIgst = invGrand.compareTo(BigDecimal.ZERO) > 0
                        ? invoice.getIgstTotal().multiply(cnAmount).divide(invGrand, 2, RoundingMode.HALF_UP).min(remIgst)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            } else {
                cnIgst = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                cnCgst = invGrand.compareTo(BigDecimal.ZERO) > 0
                        ? invoice.getCgstTotal().multiply(cnAmount).divide(invGrand, 2, RoundingMode.HALF_UP).min(remCgst)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                cnSgst = invGrand.compareTo(BigDecimal.ZERO) > 0
                        ? invoice.getSgstTotal().multiply(cnAmount).divide(invGrand, 2, RoundingMode.HALF_UP).min(remSgst)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            }
            cnTaxable = cnAmount.subtract(cnCgst).subtract(cnSgst).subtract(cnIgst).setScale(2, RoundingMode.HALF_UP);
            if (cnTaxable.compareTo(remTaxable) > 0 && cnAmount.compareTo(remainingCreditable) < 0) {
                cnTaxable = remTaxable;
            }
        }
        if (cnTaxable.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Credit note tax breakdown exceeds invoice taxable value");
        }

        String cnNumber = "CN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        CreditNote cn = new CreditNote();
        cn.setCreditNoteNumber(cnNumber);
        cn.setInvoice(invoice);
        cn.setCreditDate(req.creditDate() != null ? req.creditDate() : LocalDate.now());
        cn.setAmount(cnAmount);
        cn.setTaxableAmount(cnTaxable);
        cn.setCgstAmount(cnCgst);
        cn.setSgstAmount(cnSgst);
        cn.setIgstAmount(cnIgst);
        cn.setReason(req.reason().trim());
        cn.setCreatedBy(currentUser);
        creditNoteRepository.save(cn);

        invoice.setCreditNoteAmount(invoice.getCreditNoteAmount().add(cn.getAmount()).setScale(2, RoundingMode.HALF_UP));
        boolean cancelled = invoice.getCreditNoteAmount().compareTo(invoice.getGrandTotal()) >= 0;
        if (cancelled) {
            invoice.setStatus(InvoiceStatus.CANCELLED);
            if (!hasConfirmedDispatch) {
                invoice.setFulfilmentStatus("CANCELLED");
                if (lockedOrder.getStatus() == OrderStatus.INVOICED) {
                    OffsetDateTime now = OffsetDateTime.now();
                    lockedOrder.setStatus(OrderStatus.CANCELLED);
                    lockedOrder.setCancelledBy(currentUser);
                    lockedOrder.setCancelledAt(now);
                    lockedOrder.setCancellationReason(
                            "Invoice " + invoice.getInvoiceNumber() + " cancelled via credit note: " + req.reason().trim());
                    lockedOrder.setUpdatedAt(now);
                    salesOrderRepository.save(lockedOrder);
                }
            }
        }
        Invoice saved = invoiceRepository.save(invoice);

        String dispatchNote = hasConfirmedDispatch
                ? " [goods already dispatched; financial reversal only, stock unchanged]"
                : " [pre-dispatch reversal]";
        auditService.log("INVOICE", saved.getId(), cancelled ? "INVOICE_CANCELLED" : "CREDIT_NOTE_CREATED",
                cnNumber + " ₹" + cn.getAmount()
                        + " (Taxable ₹" + cnTaxable
                        + (invoice.isInterState()
                        ? ", IGST ₹" + cnIgst
                        : ", CGST ₹" + cnCgst + ", SGST ₹" + cnSgst)
                        + ") against " + saved.getInvoiceNumber()
                        + " by " + currentUser.getUsername() + dispatchNote + " reason: " + req.reason().trim());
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
    public List<CreditNoteDto> listCreditNotes(Long invoiceId) {
        Invoice inv = invoiceRepository.findDetailedById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invoiceId));
        verifyInvoiceAccess(inv);
        return creditNoteRepository.findByInvoiceIdOrderByCreditDateDescIdDesc(invoiceId).stream()
                .map(CreditNoteDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public byte[] generatePdf(Long id) {
        Invoice inv = invoiceRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + id));
        verifyInvoiceAccess(inv);
        return invoicePdfService.generateInvoicePdf(inv);
    }

    private boolean isSalesmanOnly(User user) {
        return user.getRoles().stream().allMatch(r -> r.getName() == RoleName.SALESMAN);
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
            throw new AccessDeniedException(
                    "Access denied: invoice belongs to another salesman or unassigned customer");
        }
    }

    public static LocalDate calculateDueDate(LocalDate invoiceDate, String paymentTerms) {
        if (invoiceDate == null) {
            return null;
        }
        if (paymentTerms == null || paymentTerms.isBlank()) {
            return invoiceDate.plusDays(30);
        }
        String normalized = paymentTerms.trim().toLowerCase();
        if (normalized.contains("cash") || normalized.contains("immediate")
                || normalized.contains("cod") || normalized.contains("advance")
                || normalized.contains("receipt")) {
            return invoiceDate;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)").matcher(normalized);
        if (m.find()) {
            int days = Math.max(0, Integer.parseInt(m.group(1)));
            return invoiceDate.plusDays(days);
        }
        return invoiceDate.plusDays(30);
    }

    public String resolveFinancialYear(LocalDate date) {
        int year = date.getYear();
        int startYear = (date.getMonthValue() >= 4) ? year : year - 1;
        int endYearShort = (startYear + 1) % 100;
        return String.format("%d-%02d", startYear, endYearShort);
    }

    private String formatBillingAddress(Customer customer) {
        StringBuilder sb = new StringBuilder();
        if (customer.getBillingAddress() != null && !customer.getBillingAddress().isBlank()) {
            sb.append(customer.getBillingAddress().trim());
        }
        if (customer.getCity() != null && !customer.getCity().isBlank()) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(customer.getCity().trim());
        }
        if (customer.getState() != null && !customer.getState().isBlank()) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(customer.getState().trim());
        }
        if (customer.getPincode() != null && !customer.getPincode().isBlank()) {
            if (!sb.isEmpty()) sb.append(" - ");
            sb.append(customer.getPincode().trim());
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    private InvoiceDto toDto(Invoice inv) {
        List<Dispatch> allDispatches = dispatchRepository.findByInvoiceIdOrderByDispatchDateDescIdDesc(inv.getId());
        List<DispatchDto> dispatchDtos = allDispatches.stream().map(DispatchDto::from).toList();
        DispatchDto latestConfirmed = dispatchDtos.stream()
                .filter(d -> d.status() == DispatchStatus.CONFIRMED)
                .findFirst()
                .orElse(null);

        boolean fullyDispatched = "DISPATCHED".equalsIgnoreCase(inv.getFulfilmentStatus())
                || inv.getSalesOrder().getStatus() == OrderStatus.DISPATCHED;

        return new InvoiceDto(
                inv.getId(),
                inv.getInvoiceNumber(),
                inv.getFinancialYear(),
                inv.getInvoiceDate(),
                inv.getDueDate() != null ? inv.getDueDate() : calculateDueDate(inv.getInvoiceDate(), inv.getCustomer().getPaymentTerms()),
                inv.getSalesOrder().getId(),
                inv.getSalesOrder().getOrderNumber(),
                inv.getCustomer().getId(),
                inv.getCustomerName() != null ? inv.getCustomerName() : inv.getCustomer().getName(),
                inv.getCustomerBillingAddress(),
                inv.getCustomerGstin(),
                inv.getSellerName() != null ? inv.getSellerName() : appProperties.getFactory().getName(),
                inv.getSellerAddress() != null ? inv.getSellerAddress() : appProperties.getFactory().getAddress(),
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
                inv.getTermsAndConditions(),
                inv.getStatus(),
                inv.getFulfilmentStatus(),
                fullyDispatched,
                latestConfirmed,
                dispatchDtos,
                inv.getItems().stream().map(InvoiceItemDto::from).toList()
        );
    }
}

package com.factory.orderaudit.payment;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.invoice.CreditNote;
import com.factory.orderaudit.invoice.CreditNoteRepository;
import com.factory.orderaudit.invoice.Invoice;
import com.factory.orderaudit.invoice.InvoiceRepository;
import com.factory.orderaudit.invoice.InvoiceService;
import com.factory.orderaudit.invoice.InvoiceStatus;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.factory.orderaudit.payment.PaymentDtos.*;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final CustomerRepository customerRepository;
    private final InvoiceRepository invoiceRepository;
    private final CreditNoteRepository creditNoteRepository;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional
    public PaymentDto recordPayment(CreatePaymentRequest req) {
        User currentUser = userService.getCurrentUser();
        Customer customer = customerRepository.findById(req.customerId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found: " + req.customerId()));

        BigDecimal paymentAmount = req.amount().setScale(2, RoundingMode.HALF_UP);
        LocalDate payDate = req.paymentDate() != null ? req.paymentDate() : LocalDate.now();

        Payment payment = new Payment();
        payment.setPaymentNumber("PAY-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        payment.setCustomer(customer);
        payment.setPaymentDate(payDate);
        payment.setAmount(paymentAmount);
        payment.setPaymentMode(req.paymentMode().trim().toUpperCase());
        payment.setReferenceNumber(req.referenceNumber());
        payment.setNotes(req.notes());
        payment.setStatus(PaymentStatus.RECORDED);
        payment.setRecordedBy(currentUser);

        if (req.allocations() != null && !req.allocations().isEmpty()) {
            // Acquire pessimistic row locks in ascending invoice ID order to prevent deadlocks and over-allocation
            Set<Long> seenInvoiceIds = new HashSet<>();
            for (AllocationRequest allocReq : req.allocations()) {
                if (!seenInvoiceIds.add(allocReq.invoiceId())) {
                    throw new BusinessException("Duplicate invoice allocation in single payment: " + allocReq.invoiceId());
                }
            }

            List<Long> sortedInvoiceIds = seenInvoiceIds.stream().sorted().toList();
            Map<Long, Invoice> lockedInvoices = new LinkedHashMap<>();
            for (Long invId : sortedInvoiceIds) {
                Invoice locked = invoiceRepository.findWithLockById(invId)
                        .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invId));
                lockedInvoices.put(invId, locked);
            }

            BigDecimal totalAllocated = BigDecimal.ZERO;
            for (AllocationRequest allocReq : req.allocations()) {
                Invoice invoice = lockedInvoices.get(allocReq.invoiceId());
                if (!invoice.getCustomer().getId().equals(customer.getId())) {
                    throw new BusinessException("Invoice " + invoice.getInvoiceNumber() + " does not belong to customer " + customer.getName());
                }
                if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
                    throw new BusinessException("Cannot allocate payment to cancelled invoice " + invoice.getInvoiceNumber());
                }

                BigDecimal allocAmt = allocReq.amount().setScale(2, RoundingMode.HALF_UP);
                BigDecimal invoiceOutstanding = invoice.getOutstandingAmount();
                if (allocAmt.compareTo(invoiceOutstanding) > 0) {
                    throw new BusinessException(String.format(
                            "Allocation amount ₹%s exceeds invoice %s outstanding balance ₹%s",
                            allocAmt, invoice.getInvoiceNumber(), invoiceOutstanding));
                }

                totalAllocated = totalAllocated.add(allocAmt);
                if (totalAllocated.compareTo(paymentAmount) > 0) {
                    throw new BusinessException("Total allocations exceed payment amount ₹" + paymentAmount);
                }

                PaymentAllocation pa = new PaymentAllocation();
                pa.setPayment(payment);
                pa.setInvoice(invoice);
                pa.setAllocatedAmount(allocAmt);
                pa.setReversed(false);
                payment.getAllocations().add(pa);

                invoice.setAllocatedAmount(invoice.getAllocatedAmount().add(allocAmt).setScale(2, RoundingMode.HALF_UP));
                if (invoice.getOutstandingAmount().compareTo(BigDecimal.ZERO) == 0) {
                    invoice.setStatus(InvoiceStatus.PAID);
                } else {
                    invoice.setStatus(InvoiceStatus.PARTIALLY_PAID);
                }
                invoiceRepository.save(invoice);
            }
        }

        Payment saved = paymentRepository.save(payment);
        auditService.log("PAYMENT", saved.getId(), "RECORDED",
                saved.getPaymentNumber() + " ₹" + saved.getAmount() + " from " + customer.getName());
        return PaymentDto.from(saved);
    }

    @Transactional
    public PaymentDto reversePayment(Long paymentId, ReversePaymentRequest req) {
        User currentUser = userService.getCurrentUser();
        Payment payment = paymentRepository.findWithLockById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));

        if (payment.getStatus() == PaymentStatus.REVERSED) {
            throw new BusinessException("Payment " + payment.getPaymentNumber() + " is already reversed");
        }
        String reason = req.reason() != null ? req.reason().trim() : "";
        if (reason.isEmpty()) {
            throw new BusinessException("Reversal reason is mandatory");
        }

        // Lock associated invoices in deterministic ascending ID order
        List<Long> sortedInvoiceIds = payment.getAllocations().stream()
                .filter(a -> !a.isReversed())
                .map(a -> a.getInvoice().getId())
                .distinct()
                .sorted()
                .toList();
        Map<Long, Invoice> lockedInvoices = new LinkedHashMap<>();
        for (Long invId : sortedInvoiceIds) {
            Invoice locked = invoiceRepository.findWithLockById(invId)
                    .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invId));
            lockedInvoices.put(invId, locked);
        }

        OffsetDateTime now = OffsetDateTime.now();
        payment.setStatus(PaymentStatus.REVERSED);
        payment.setReversalReason(reason);
        payment.setReversedAt(now);
        payment.setReversedBy(currentUser);

        for (PaymentAllocation allocation : payment.getAllocations()) {
            if (!allocation.isReversed()) {
                allocation.setReversed(true);
                allocation.setReversedAt(now);
            }
        }
        paymentRepository.saveAndFlush(payment);

        for (Invoice inv : lockedInvoices.values()) {
            BigDecimal recomputedAllocated = paymentRepository.sumActiveAllocatedForInvoice(inv.getId())
                    .setScale(2, RoundingMode.HALF_UP);
            inv.setAllocatedAmount(recomputedAllocated);
            if (inv.getStatus() != InvoiceStatus.CANCELLED) {
                if (inv.getOutstandingAmount().compareTo(BigDecimal.ZERO) == 0) {
                    inv.setStatus(InvoiceStatus.PAID);
                } else if (recomputedAllocated.compareTo(BigDecimal.ZERO) > 0) {
                    inv.setStatus(InvoiceStatus.PARTIALLY_PAID);
                } else {
                    inv.setStatus(InvoiceStatus.POSTED);
                }
            }
            invoiceRepository.save(inv);
        }

        auditService.log("PAYMENT", payment.getId(), "PAYMENT_REVERSED",
                payment.getPaymentNumber() + " ₹" + payment.getAmount()
                        + " reversed by " + currentUser.getUsername() + " reason: " + reason);
        return PaymentDto.from(payment);
    }

    @Transactional(readOnly = true)
    public List<PaymentDto> list(Long customerId, LocalDate fromDate, LocalDate toDate) {
        return paymentRepository.search(customerId, fromDate, toDate).stream()
                .map(PaymentDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CustomerReceivableDto> getReceivablesAgeing(LocalDate asOfDate) {
        LocalDate refDate = asOfDate != null ? asOfDate : LocalDate.now();
        List<InvoiceAgeingDto> invoiceRows = getInvoiceReceivablesAgeing(refDate, null);
        List<Payment> activePayments = paymentRepository.findActiveOnOrBefore(refDate);

        Map<Long, Customer> customerMap = new LinkedHashMap<>();
        Map<Long, BigDecimal> receiptsByCust = new LinkedHashMap<>();
        Map<Long, BigDecimal> unallocByCust = new LinkedHashMap<>();
        for (Payment p : activePayments) {
            Customer c = p.getCustomer();
            customerMap.putIfAbsent(c.getId(), c);
            receiptsByCust.merge(c.getId(), p.getAmount(), BigDecimal::add);
            BigDecimal activeAlloc = p.getAllocations().stream()
                    .filter(a -> !a.isReversed())
                    .map(PaymentAllocation::getAllocatedAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal unalloc = p.getAmount().subtract(activeAlloc).max(BigDecimal.ZERO);
            unallocByCust.merge(c.getId(), unalloc, BigDecimal::add);
        }

        Map<Long, List<InvoiceAgeingDto>> invByCust = new LinkedHashMap<>();
        for (InvoiceAgeingDto row : invoiceRows) {
            invByCust.computeIfAbsent(row.customerId(), k -> new ArrayList<>()).add(row);
        }

        Set<Long> allCustIds = new LinkedHashSet<>();
        allCustIds.addAll(invByCust.keySet());
        allCustIds.addAll(customerMap.keySet());

        List<CustomerReceivableDto> result = new ArrayList<>();
        for (Long custId : allCustIds) {
            List<InvoiceAgeingDto> custRows = invByCust.getOrDefault(custId, List.of());
            Customer c = customerMap.get(custId);
            if (c == null && !custRows.isEmpty()) {
                c = customerRepository.findById(custId).orElse(null);
            }
            String custName = !custRows.isEmpty() ? custRows.getFirst().customerName() : (c != null ? c.getName() : "Customer #" + custId);
            String custType = !custRows.isEmpty() ? custRows.getFirst().customerType() : (c != null ? c.getCustomerType().name() : "");

            BigDecimal totalInvoiced = BigDecimal.ZERO;
            BigDecimal totalPaid = BigDecimal.ZERO;
            BigDecimal totalCredit = BigDecimal.ZERO;
            BigDecimal outstanding = BigDecimal.ZERO;
            BigDecimal currentNotDue = BigDecimal.ZERO;
            BigDecimal d1To30 = BigDecimal.ZERO;
            BigDecimal d31To60 = BigDecimal.ZERO;
            BigDecimal d61To90 = BigDecimal.ZERO;
            BigDecimal d90Plus = BigDecimal.ZERO;

            for (InvoiceAgeingDto row : custRows) {
                totalInvoiced = totalInvoiced.add(row.grandTotal());
                totalPaid = totalPaid.add(row.paidAmount());
                totalCredit = totalCredit.add(row.creditNoteAmount());
                outstanding = outstanding.add(row.outstandingAmount());
                currentNotDue = currentNotDue.add(row.currentNotDue());
                d1To30 = d1To30.add(row.days1To30());
                d31To60 = d31To60.add(row.days31To60());
                d61To90 = d61To90.add(row.days61To90());
                d90Plus = d90Plus.add(row.days90Plus());
            }

            BigDecimal totalReceipts = receiptsByCust.getOrDefault(custId, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal unallocAdvance = unallocByCust.getOrDefault(custId, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal netReceivable = outstanding.subtract(unallocAdvance).setScale(2, RoundingMode.HALF_UP);
            BigDecimal overdueBalance = d1To30.add(d31To60).add(d61To90).add(d90Plus).setScale(2, RoundingMode.HALF_UP);
            BigDecimal compat0To30 = currentNotDue.add(d1To30).setScale(2, RoundingMode.HALF_UP);

            result.add(new CustomerReceivableDto(
                    custId,
                    custName,
                    custType,
                    totalInvoiced.setScale(2, RoundingMode.HALF_UP),
                    totalPaid.setScale(2, RoundingMode.HALF_UP),
                    totalReceipts,
                    unallocAdvance,
                    totalCredit.setScale(2, RoundingMode.HALF_UP),
                    outstanding.setScale(2, RoundingMode.HALF_UP),
                    netReceivable,
                    overdueBalance,
                    currentNotDue.setScale(2, RoundingMode.HALF_UP),
                    d1To30.setScale(2, RoundingMode.HALF_UP),
                    d31To60.setScale(2, RoundingMode.HALF_UP),
                    d61To90.setScale(2, RoundingMode.HALF_UP),
                    d90Plus.setScale(2, RoundingMode.HALF_UP),
                    compat0To30,
                    d31To60.setScale(2, RoundingMode.HALF_UP),
                    d61To90.setScale(2, RoundingMode.HALF_UP),
                    d90Plus.setScale(2, RoundingMode.HALF_UP)
            ));
        }

        return result;
    }

    @Transactional(readOnly = true)
    public List<InvoiceAgeingDto> getInvoiceReceivablesAgeing(LocalDate asOfDate, Long customerId) {
        LocalDate refDate = asOfDate != null ? asOfDate : LocalDate.now();
        List<Invoice> invoices = invoiceRepository.search(customerId, null, refDate);
        List<Payment> activePayments = paymentRepository.findActiveOnOrBefore(refDate);
        List<CreditNote> creditNotes = creditNoteRepository.search(null, refDate);

        Map<Long, BigDecimal> activePaidByInv = new HashMap<>();
        for (Payment p : activePayments) {
            for (PaymentAllocation pa : p.getAllocations()) {
                if (!pa.isReversed()) {
                    activePaidByInv.merge(pa.getInvoice().getId(), pa.getAllocatedAmount(), BigDecimal::add);
                }
            }
        }

        Map<Long, BigDecimal> cnByInv = new HashMap<>();
        for (CreditNote cn : creditNotes) {
            cnByInv.merge(cn.getInvoice().getId(), cn.getAmount(), BigDecimal::add);
        }

        List<InvoiceAgeingDto> rows = new ArrayList<>();
        for (Invoice inv : invoices) {
            if (inv.getStatus() == InvoiceStatus.CANCELLED) {
                continue;
            }
            Customer c = inv.getCustomer();
            BigDecimal paidOnInv = activePaidByInv.getOrDefault(inv.getId(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal cnOnInv = cnByInv.getOrDefault(inv.getId(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal outstanding = inv.getGrandTotal()
                    .subtract(paidOnInv)
                    .subtract(cnOnInv)
                    .max(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);

            LocalDate dueDate = inv.getDueDate() != null
                    ? inv.getDueDate()
                    : InvoiceService.calculateDueDate(inv.getInvoiceDate(), c.getPaymentTerms());

            long rawOverdueDays = ChronoUnit.DAYS.between(dueDate, refDate);
            long overdueDays = outstanding.compareTo(BigDecimal.ZERO) > 0 ? Math.max(0L, rawOverdueDays) : 0L;

            BigDecimal curr = BigDecimal.ZERO;
            BigDecimal d1To30 = BigDecimal.ZERO;
            BigDecimal d31To60 = BigDecimal.ZERO;
            BigDecimal d61To90 = BigDecimal.ZERO;
            BigDecimal d90Plus = BigDecimal.ZERO;
            String bucket = "SETTLED";

            if (outstanding.compareTo(BigDecimal.ZERO) > 0) {
                if (rawOverdueDays <= 0) {
                    curr = outstanding;
                    bucket = "CURRENT";
                } else if (rawOverdueDays <= 30) {
                    d1To30 = outstanding;
                    bucket = "1_30";
                } else if (rawOverdueDays <= 60) {
                    d31To60 = outstanding;
                    bucket = "31_60";
                } else if (rawOverdueDays <= 90) {
                    d61To90 = outstanding;
                    bucket = "61_90";
                } else {
                    d90Plus = outstanding;
                    bucket = "90_PLUS";
                }
            }

            rows.add(new InvoiceAgeingDto(
                    inv.getId(),
                    inv.getInvoiceNumber(),
                    c.getId(),
                    inv.getCustomerName() != null ? inv.getCustomerName() : c.getName(),
                    c.getCustomerType().name(),
                    inv.getInvoiceDate(),
                    dueDate,
                    inv.getGrandTotal().setScale(2, RoundingMode.HALF_UP),
                    paidOnInv,
                    cnOnInv,
                    outstanding,
                    overdueDays,
                    bucket,
                    curr.setScale(2, RoundingMode.HALF_UP),
                    d1To30.setScale(2, RoundingMode.HALF_UP),
                    d31To60.setScale(2, RoundingMode.HALF_UP),
                    d61To90.setScale(2, RoundingMode.HALF_UP),
                    d90Plus.setScale(2, RoundingMode.HALF_UP),
                    inv.getStatus().name()
            ));
        }
        return rows;
    }
}

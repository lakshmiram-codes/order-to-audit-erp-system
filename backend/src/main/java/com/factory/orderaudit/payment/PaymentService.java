package com.factory.orderaudit.payment;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.invoice.Invoice;
import com.factory.orderaudit.invoice.InvoiceRepository;
import com.factory.orderaudit.invoice.InvoiceStatus;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.factory.orderaudit.payment.PaymentDtos.*;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final CustomerRepository customerRepository;
    private final InvoiceRepository invoiceRepository;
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
        payment.setRecordedBy(currentUser);

        if (req.allocations() != null && !req.allocations().isEmpty()) {
            // Acquire pessimistic row locks in ascending invoice ID order to prevent deadlocks and over-allocation
            List<Long> sortedInvoiceIds = req.allocations().stream()
                    .map(AllocationRequest::invoiceId)
                    .distinct()
                    .sorted()
                    .toList();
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

    @Transactional(readOnly = true)
    public List<PaymentDto> list(Long customerId, LocalDate fromDate, LocalDate toDate) {
        return paymentRepository.search(customerId, fromDate, toDate).stream()
                .map(PaymentDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CustomerReceivableDto> getReceivablesAgeing(LocalDate asOfDate) {
        LocalDate refDate = asOfDate != null ? asOfDate : LocalDate.now();
        List<Invoice> invoices = invoiceRepository.search(null, null, null);

        Map<Long, List<Invoice>> byCustomer = new LinkedHashMap<>();
        for (Invoice inv : invoices) {
            if (inv.getStatus() == InvoiceStatus.CANCELLED) {
                continue;
            }
            byCustomer.computeIfAbsent(inv.getCustomer().getId(), k -> new ArrayList<>()).add(inv);
        }

        List<CustomerReceivableDto> result = new ArrayList<>();
        for (List<Invoice> custInvoices : byCustomer.values()) {
            Customer c = custInvoices.getFirst().getCustomer();
            BigDecimal totalInvoiced = BigDecimal.ZERO;
            BigDecimal totalPaid = BigDecimal.ZERO;
            BigDecimal totalCredit = BigDecimal.ZERO;
            BigDecimal outstanding = BigDecimal.ZERO;
            BigDecimal b0_30 = BigDecimal.ZERO;
            BigDecimal b31_60 = BigDecimal.ZERO;
            BigDecimal b61_90 = BigDecimal.ZERO;
            BigDecimal b90Plus = BigDecimal.ZERO;

            for (Invoice inv : custInvoices) {
                totalInvoiced = totalInvoiced.add(inv.getGrandTotal());
                totalPaid = totalPaid.add(inv.getAllocatedAmount());
                totalCredit = totalCredit.add(inv.getCreditNoteAmount());
                BigDecimal due = inv.getOutstandingAmount();
                outstanding = outstanding.add(due);

                if (due.compareTo(BigDecimal.ZERO) > 0) {
                    long days = Math.max(0, ChronoUnit.DAYS.between(inv.getInvoiceDate(), refDate));
                    if (days <= 30) {
                        b0_30 = b0_30.add(due);
                    } else if (days <= 60) {
                        b31_60 = b31_60.add(due);
                    } else if (days <= 90) {
                        b61_90 = b61_90.add(due);
                    } else {
                        b90Plus = b90Plus.add(due);
                    }
                }
            }

            result.add(new CustomerReceivableDto(
                    c.getId(),
                    c.getName(),
                    c.getCustomerType().name(),
                    totalInvoiced.setScale(2, RoundingMode.HALF_UP),
                    totalPaid.setScale(2, RoundingMode.HALF_UP),
                    totalCredit.setScale(2, RoundingMode.HALF_UP),
                    outstanding.setScale(2, RoundingMode.HALF_UP),
                    b0_30.setScale(2, RoundingMode.HALF_UP),
                    b31_60.setScale(2, RoundingMode.HALF_UP),
                    b61_90.setScale(2, RoundingMode.HALF_UP),
                    b90Plus.setScale(2, RoundingMode.HALF_UP)
            ));
        }

        return result;
    }
}

package com.factory.orderaudit;

import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.invoice.Invoice;
import com.factory.orderaudit.invoice.InvoiceDtos.CreateInvoiceRequest;
import com.factory.orderaudit.invoice.InvoiceDtos.InvoiceDto;
import com.factory.orderaudit.invoice.InvoiceRepository;
import com.factory.orderaudit.invoice.InvoiceService;
import com.factory.orderaudit.payment.PaymentDtos.AllocationRequest;
import com.factory.orderaudit.payment.PaymentDtos.CreatePaymentRequest;
import com.factory.orderaudit.payment.PaymentService;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.sales.SalesDtos.CreateOrderRequest;
import com.factory.orderaudit.sales.SalesDtos.OrderItemRequest;
import com.factory.orderaudit.sales.SalesOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class AccountingConcurrencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SalesOrderService salesOrderService;

    @Autowired
    private InvoiceService invoiceService;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ProductRepository productRepository;

    private void runAsAdmin(Runnable action) {
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        SecurityContextHolder.setContext(ctx);
        try {
            action.run();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void preventsConcurrentPaymentOverAllocationWithPessimisticLock() throws Exception {
        Long retailerAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getId();
        Long murukkuId = productRepository.findBySku("MRK-200G").orElseThrow().getId();

        final Long[] invoiceIdHolder = new Long[1];
        runAsAdmin(() -> {
            // 20 packets * 50 + 5% GST = Rs 1050.00
            var order = salesOrderService.createOrder(new CreateOrderRequest(
                    retailerAId, LocalDate.now(), "Concurrency payment test", null,
                    List.of(new OrderItemRequest(murukkuId, new BigDecimal("20"), "packet", null))
            ));
            salesOrderService.approveOrder(order.id(), true);
            InvoiceDto inv = invoiceService.createInvoiceForOrder(new CreateInvoiceRequest(order.id(), LocalDate.now()));
            invoiceIdHolder[0] = inv.id();
        });
        Long invoiceId = invoiceIdHolder[0];

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures = new AtomicInteger(0);

        Callable<Void> payTask = () -> {
            gate.await();
            runAsAdmin(() -> {
                try {
                    paymentService.recordPayment(new CreatePaymentRequest(
                            retailerAId,
                            LocalDate.now(),
                            new BigDecimal("700.00"),
                            "UPI",
                            "REF-" + UUID.randomUUID().toString().substring(0, 6),
                            "Concurrent payment test",
                            List.of(new AllocationRequest(invoiceId, new BigDecimal("700.00")))
                    ));
                    successes.incrementAndGet();
                } catch (Exception ex) {
                    failures.incrementAndGet();
                }
            });
            return null;
        };

        Future<Void> f1 = pool.submit(payTask);
        Future<Void> f2 = pool.submit(payTask);
        gate.countDown();
        f1.get(15, TimeUnit.SECONDS);
        f2.get(15, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(1, successes.get(), "Exactly one concurrent 700.00 payment may succeed on a 1050.00 invoice");
        assertEquals(1, failures.get(), "Second concurrent 700.00 payment must be rejected to prevent over-allocation");

        Invoice updated = invoiceRepository.findById(invoiceId).orElseThrow();
        assertEquals(0, new BigDecimal("700.00").compareTo(updated.getAllocatedAmount()));
        assertEquals(0, new BigDecimal("350.00").compareTo(updated.getOutstandingAmount()));
    }

    @Test
    void generatesUniqueSequentialInvoiceNumbersUnderConcurrency() throws Exception {
        Long retailerAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getId();
        Long murukkuId = productRepository.findBySku("MRK-200G").orElseThrow().getId();
        LocalDate testDate = LocalDate.of(2028, 6, 15); // Isolated FY 2028-29

        List<Long> orderIds = new ArrayList<>();
        runAsAdmin(() -> {
            for (int i = 0; i < 5; i++) {
                var order = salesOrderService.createOrder(new CreateOrderRequest(
                        retailerAId, testDate, "Concurrent inv #" + i, null,
                        List.of(new OrderItemRequest(murukkuId, new BigDecimal("2"), "packet", null))
                ));
                salesOrderService.approveOrder(order.id(), true);
                orderIds.add(order.id());
            }
        });

        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        for (Long orderId : orderIds) {
            futures.add(pool.submit(() -> {
                gate.await();
                final String[] number = new String[1];
                runAsAdmin(() -> {
                    InvoiceDto dto = invoiceService.createInvoiceForOrder(new CreateInvoiceRequest(orderId, testDate));
                    number[0] = dto.invoiceNumber();
                });
                return number[0];
            }));
        }

        gate.countDown();
        Set<String> generated = new TreeSet<>();
        for (Future<String> f : futures) {
            generated.add(f.get(15, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertEquals(5, generated.size(), "All 5 concurrent invoices must get unique sequential numbers");
        assertEquals(Set.of(
                "INV/2028-29/0001",
                "INV/2028-29/0002",
                "INV/2028-29/0003",
                "INV/2028-29/0004",
                "INV/2028-29/0005"
        ), generated);
    }
}

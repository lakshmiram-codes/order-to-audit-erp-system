package com.factory.orderaudit;

import com.factory.orderaudit.exception.InsufficientStockException;
import com.factory.orderaudit.inventory.InventoryDtos.CreateInventoryItemRequest;
import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemType;
import com.factory.orderaudit.inventory.InventoryService;
import com.factory.orderaudit.inventory.StockTransactionType;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ConcurrencyAndIntegrityIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private UserRepository userRepository;

    @Test
    void preventsConcurrentOverConsumptionWithPessimisticLock() throws Exception {
        User admin = userRepository.findByUsername("admin").orElseThrow();
        String code = "TEST-LOCK-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem item = inventoryService.createInventoryItem(new CreateInventoryItemRequest(
                code, "Concurrency Test Item", InventoryItemType.FINISHED_GOOD, "packet", BigDecimal.TEN
        ));
        inventoryService.recordReceipt(
                item.getId(), new BigDecimal("50"), "packet", new BigDecimal("30"),
                StockTransactionType.OPENING, "TEST", item.getId(), "TEST-OPEN",
                LocalDate.now(), admin, "Isolated concurrency test stock"
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger insufficientFailures = new AtomicInteger(0);

        Callable<Void> task = () -> {
            startGate.await();
            try {
                inventoryService.consumeStock(
                        item.getId(),
                        new BigDecimal("35"),
                        "packet",
                        StockTransactionType.DISPATCH,
                        "TEST_DISPATCH",
                        999L,
                        "TEST-CONC",
                        LocalDate.now(),
                        admin,
                        "Concurrency lock check"
                );
                successes.incrementAndGet();
            } catch (InsufficientStockException ex) {
                insufficientFailures.incrementAndGet();
            }
            return null;
        };

        Future<Void> f1 = pool.submit(task);
        Future<Void> f2 = pool.submit(task);
        startGate.countDown();
        f1.get(15, TimeUnit.SECONDS);
        f2.get(15, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(1, successes.get(), "Only one concurrent 35-packet dispatch can succeed out of 50 packets");
        assertEquals(1, insufficientFailures.get(), "Second concurrent dispatch must fail with InsufficientStockException");
    }
}

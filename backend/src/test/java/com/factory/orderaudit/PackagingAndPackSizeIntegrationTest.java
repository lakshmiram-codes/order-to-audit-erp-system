package com.factory.orderaudit;

import com.factory.orderaudit.bom.BomDtos.BomItemRequest;
import com.factory.orderaudit.bom.BomDtos.CreateBomRequest;
import com.factory.orderaudit.bom.BomService;
import com.factory.orderaudit.bom.PackagingRule;
import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.exception.InsufficientStockException;
import com.factory.orderaudit.inventory.InventoryDtos.CreateInventoryItemRequest;
import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemType;
import com.factory.orderaudit.inventory.InventoryService;
import com.factory.orderaudit.inventory.StockBalanceRepository;
import com.factory.orderaudit.inventory.StockTransactionType;
import com.factory.orderaudit.invoice.InvoiceDtos.CreateInvoiceRequest;
import com.factory.orderaudit.invoice.InvoiceService;
import com.factory.orderaudit.product.ProductDtos.CreatePackSizeRequest;
import com.factory.orderaudit.product.ProductDtos.CreateProductRequest;
import com.factory.orderaudit.product.ProductDtos.ProductDto;
import com.factory.orderaudit.product.ProductService;
import com.factory.orderaudit.production.ProductionDtos.*;
import com.factory.orderaudit.production.ProductionService;
import com.factory.orderaudit.sales.SalesDtos.CreateOrderRequest;
import com.factory.orderaudit.sales.SalesDtos.OrderItemRequest;
import com.factory.orderaudit.sales.SalesOrderService;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PackagingAndPackSizeIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private StockBalanceRepository stockBalanceRepository;

    @Autowired
    private BomService bomService;

    @Autowired
    private ProductionService productionService;

    @Autowired
    private SalesOrderService salesOrderService;

    @Autowired
    private InvoiceService invoiceService;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private UserRepository userRepository;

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
    void handlesMultipleBomPackagingMaterialsWithDifferentRatiosWithoutHardcodedNames() {
        User admin = userRepository.findByUsername("admin").orElseThrow();
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        final Long[] ids = new Long[5]; // [0]=productId, [1]=rawId, [2]=filmId, [3]=labelId, [4]=boxId
        runAsAdmin(() -> {
            ProductDto prod = productService.createProduct(new CreateProductRequest(
                    "MIX-" + suffix, "Madras Mixture " + suffix, "Snacks", "19059090",
                    new BigDecimal("5.00"), new BigDecimal("60.00"), "packet", new BigDecimal("200"), 10
            ));

            // Intentionally avoid "pouch" or "carton" in item names to verify BOM-driven rules
            InventoryItem raw = inventoryService.createInventoryItem(new CreateInventoryItemRequest(
                    "RAW-" + suffix, "Gram Flour Base", InventoryItemType.RAW_MATERIAL, "kg", BigDecimal.TEN));
            InventoryItem film = inventoryService.createInventoryItem(new CreateInventoryItemRequest(
                    "PKG-A-" + suffix, "Silver Foil Wrapper", InventoryItemType.PACKAGING_MATERIAL, "piece", BigDecimal.TEN));
            InventoryItem label = inventoryService.createInventoryItem(new CreateInventoryItemRequest(
                    "PKG-B-" + suffix, "Front & Back Sticker", InventoryItemType.PACKAGING_MATERIAL, "piece", BigDecimal.TEN));
            InventoryItem masterCase = inventoryService.createInventoryItem(new CreateInventoryItemRequest(
                    "PKG-C-" + suffix, "Master Shipper Crate", InventoryItemType.PACKAGING_MATERIAL, "piece", BigDecimal.ONE));

            inventoryService.recordReceipt(raw.getId(), new BigDecimal("100"), "kg", new BigDecimal("80"),
                    StockTransactionType.OPENING, "TEST", raw.getId(), "OPEN-R", LocalDate.now(), admin, "open");
            inventoryService.recordReceipt(film.getId(), new BigDecimal("500"), "piece", new BigDecimal("2"),
                    StockTransactionType.OPENING, "TEST", film.getId(), "OPEN-F", LocalDate.now(), admin, "open");
            inventoryService.recordReceipt(label.getId(), new BigDecimal("600"), "piece", new BigDecimal("1"),
                    StockTransactionType.OPENING, "TEST", label.getId(), "OPEN-L", LocalDate.now(), admin, "open");
            inventoryService.recordReceipt(masterCase.getId(), new BigDecimal("50"), "piece", new BigDecimal("25"),
                    StockTransactionType.OPENING, "TEST", masterCase.getId(), "OPEN-M", LocalDate.now(), admin, "open");

            // 1 batch = 100 packets: requires 100 wrappers (1/pkt), 200 stickers (2/pkt), 10 crates (1 crate = 10 pkts)
            bomService.create(new CreateBomRequest(
                    prod.id(), BigDecimal.ONE, new BigDecimal("100"), "packet", LocalDate.now(), "BOM-driven pkg test", true,
                    List.of(
                            new BomItemRequest(raw.getId(), new BigDecimal("20"), "kg", PackagingRule.BOM_PROPORTIONAL),
                            new BomItemRequest(film.getId(), new BigDecimal("100"), "piece", PackagingRule.UNIT_PACK),
                            new BomItemRequest(label.getId(), new BigDecimal("200"), "piece", PackagingRule.BOM_PROPORTIONAL),
                            new BomItemRequest(masterCase.getId(), new BigDecimal("10"), "piece", PackagingRule.OUTER_CARTON)
                    )
            ));

            var run = productionService.createRun(new CreateProductionRunRequest(
                    prod.id(), null, null, BigDecimal.ONE, LocalDate.now(), "Test BOM packaging"
            ));
            productionService.issueMaterials(run.id(), new IssueMaterialsRequest(List.of(
                    new MaterialIssueItemRequest(raw.getId(), new BigDecimal("20"), "kg", BigDecimal.ZERO)
            )));

            // Produce 90 good packets with explicit packaging usage for wrapper (90 used, 4 damaged)
            // Sticker scales by BOM ratio (2 per packet => 180 used), Master Crate uses ceil(90 / 10) = 9 used
            productionService.recordOutputAndPost(run.id(), new RecordOutputRequest(
                    new BigDecimal("90"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    null, null,
                    List.of(new PackagingUsageRequest(film.getId(), new BigDecimal("90"), new BigDecimal("4"), "piece")),
                    "Explicit + BOM ratio packaging test"
            ));

            ids[0] = prod.id();
            ids[1] = raw.getId();
            ids[2] = film.getId();
            ids[3] = label.getId();
            ids[4] = masterCase.getId();
        });

        // Wrapper: 500 - 90 - 4 = 406
        assertEquals(0, new BigDecimal("406").compareTo(stockBalanceRepository.findById(ids[2]).orElseThrow().getQuantityOnHand()));
        // Sticker (2 per packet): 600 - 180 = 420
        assertEquals(0, new BigDecimal("420").compareTo(stockBalanceRepository.findById(ids[3]).orElseThrow().getQuantityOnHand()));
        // Master Crate (1 per 10 packets => ceil(90/10)=9): 50 - 9 = 41
        assertEquals(0, new BigDecimal("41").compareTo(stockBalanceRepository.findById(ids[4]).orElseThrow().getQuantityOnHand()));
    }

    @Test
    void supportsSecondPackSize500gWithIsolatedStockAndSharedBom() {
        User admin = userRepository.findByUsername("admin").orElseThrow();
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Long retailerAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getId();

        runAsAdmin(() -> {
            // Create product (200 g default pack @ Rs 50)
            ProductDto prod = productService.createProduct(new CreateProductRequest(
                    "CHIPS-" + suffix, "Banana Chips " + suffix, "Snacks", "19059090",
                    new BigDecimal("5.00"), new BigDecimal("50.00"), "packet", new BigDecimal("200"), 20
            ));
            Long pack200Id = prod.packSizes().getFirst().id();

            // Add 500 g pack size @ Rs 120
            var pack500 = productService.addPackSize(prod.id(), new CreatePackSizeRequest(
                    "500 g", new BigDecimal("500"), 10, new BigDecimal("120.00")
            ));

            InventoryItem raw = inventoryService.createInventoryItem(new CreateInventoryItemRequest(
                    "RAW-CH-" + suffix, "Raw Banana", InventoryItemType.RAW_MATERIAL, "kg", BigDecimal.TEN));
            inventoryService.recordReceipt(raw.getId(), new BigDecimal("100"), "kg", new BigDecimal("40"),
                    StockTransactionType.OPENING, "TEST", raw.getId(), "OPEN-CH", LocalDate.now(), admin, "open");

            // Shared base BOM: 1 batch = 200 packets of 200 g (40 kg raw)
            bomService.create(new CreateBomRequest(
                    prod.id(), BigDecimal.ONE, new BigDecimal("200"), "packet", LocalDate.now(), "Shared chips BOM", true,
                    List.of(new BomItemRequest(raw.getId(), new BigDecimal("40"), "kg", PackagingRule.BOM_PROPORTIONAL))
            ));

            // Produce 1 batch for 500 g pack size => expected = 200 * (200/500) = 80 packets of 500 g
            var run500 = productionService.createRun(new CreateProductionRunRequest(
                    prod.id(), null, pack500.id(), BigDecimal.ONE, LocalDate.now(), "500g run"
            ));
            assertEquals(0, new BigDecimal("80").compareTo(run500.expectedOutputQty()));

            productionService.issueMaterials(run500.id(), new IssueMaterialsRequest(List.of(
                    new MaterialIssueItemRequest(raw.getId(), new BigDecimal("40"), "kg", BigDecimal.ZERO)
            )));
            productionService.recordOutputAndPost(run500.id(), new RecordOutputRequest(
                    new BigDecimal("78"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    null, null, null, "500g output"
            ));

            // 500 g stock must be 78, while 200 g stock MUST remain 0 (completely isolated!)
            assertEquals(0, new BigDecimal("78").compareTo(inventoryService.getAvailableStockForPackSize(prod.id(), pack500.id())));
            assertEquals(0, BigDecimal.ZERO.compareTo(inventoryService.getAvailableStockForPackSize(prod.id(), pack200Id)));

            // Ordering 10 packets of 200 g cannot be fulfilled using 500 g stock!
            var order200 = salesOrderService.createOrder(new CreateOrderRequest(
                    retailerAId, LocalDate.now(), "200g order", null,
                    List.of(new OrderItemRequest(prod.id(), pack200Id, new BigDecimal("10"), "packet", null))
            ));
            assertFalse(order200.stockSufficient(), "200 g order must NOT borrow stock from 500 g pack inventory");
            assertThrows(InsufficientStockException.class, () -> salesOrderService.approveOrder(order200.id(), false));

            // Ordering 10 packets of 500 g uses Rs 120 price and deducts 500 g stock (78 -> 68)
            var order500 = salesOrderService.createOrder(new CreateOrderRequest(
                    retailerAId, LocalDate.now(), "500g order", null,
                    List.of(new OrderItemRequest(prod.id(), pack500.id(), new BigDecimal("10"), "packet", null))
            ));
            assertTrue(order500.stockSufficient());
            assertEquals(0, new BigDecimal("1200.00").compareTo(order500.subtotal()));
            salesOrderService.approveOrder(order500.id(), false);
            var inv500 = invoiceService.createInvoiceForOrder(new CreateInvoiceRequest(order500.id(), LocalDate.now()));
            invoiceService.dispatchInvoice(inv500.id(), null);

            assertEquals(0, new BigDecimal("68").compareTo(inventoryService.getAvailableStockForPackSize(prod.id(), pack500.id())));
            assertEquals(0, BigDecimal.ZERO.compareTo(inventoryService.getAvailableStockForPackSize(prod.id(), pack200Id)));
        });
    }
}

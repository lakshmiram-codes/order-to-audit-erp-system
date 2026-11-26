package com.factory.orderaudit.config;

import com.factory.orderaudit.bom.BillOfMaterials;
import com.factory.orderaudit.bom.BomItem;
import com.factory.orderaudit.bom.BomRepository;
import com.factory.orderaudit.bom.BomStatus;
import com.factory.orderaudit.bom.PackagingRule;
import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.customer.CustomerAddress;
import com.factory.orderaudit.customer.CustomerAddressRepository;
import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.customer.CustomerType;
import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.product.*;
import com.factory.orderaudit.supplier.Supplier;
import com.factory.orderaudit.supplier.SupplierRepository;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

@Component
@Profile({"dev", "demo", "test"})
@Order(2)
@RequiredArgsConstructor
public class BenchmarkDataSeeder implements ApplicationRunner {

    private final AppProperties appProperties;
    private final UserRepository userRepository;
    private final CustomerRepository customerRepository;
    private final CustomerAddressRepository addressRepository;
    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final ProductPackSizeRepository packSizeRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryService inventoryService;
    private final BomRepository bomRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!appProperties.getSeed().isBenchmark() || productRepository.count() > 0) {
            return;
        }

        User admin = userRepository.findByUsername("admin").orElseThrow();
        User salesmanA = userRepository.findByUsername("salesman_a").orElseThrow();
        User salesmanB = userRepository.findByUsername("salesman_b").orElseThrow();

        // Supplier
        Supplier supplier = new Supplier();
        supplier.setCode("SUP-TRICHY");
        supplier.setName("Trichy Agro Mills Pvt. Ltd.");
        supplier.setGstin("33AAACT9876K1Z2");
        supplier.setContactPerson("Sundararajan K");
        supplier.setState("Tamil Nadu");
        supplier.setStateCode("33");
        supplier.setPincode("620018");
        supplier.setPhone("9443011122");
        supplier.setEmail("orders@trichyagromills.in");
        supplier.setAddress("Thillai Nagar Main Rd, Tiruchirappalli, Tamil Nadu");
        supplier.setPaymentTerms("Net 15");
        supplier.setSupplierCategory("RAW_MATERIAL");
        supplierRepository.save(supplier);

        // Customers
        Customer retailerA = createCustomer(
                "CUST-RET-A", "Retailer A", CustomerType.RETAILER,
                "33AAACR1111A1Z1", "Tamil Nadu", "33", "9840100001",
                "retailer.a@tnstores.in", new BigDecimal("50000.00"), salesmanA,
                "12 Big Bazaar Street", "Tiruchirappalli", "620008"
        );
        createCustomer(
                "CUST-DIST-B", "Distributor B", CustomerType.DISTRIBUTOR,
                "29AAACD2222B1Z2", "Karnataka", "29", "9845200002",
                "procurement@distributorb.in", new BigDecimal("150000.00"), salesmanB,
                "45 APMC Yard, Yeshwanthpur", "Bengaluru", "560022"
        );

        // Finished Product: Murukku 200 g
        Product murukku = new Product();
        murukku.setSku("MRK-200G");
        murukku.setName("Murukku 200 g");
        murukku.setCategory("Traditional Snacks");
        murukku.setHsnCode("19059090");
        murukku.setGstRate(new BigDecimal("5.00"));
        murukku.setBaseSellingPrice(new BigDecimal("50.00"));
        murukku.setUnitCode("packet");
        murukku.setPackWeightGrams(new BigDecimal("200.000"));
        murukku.setPacketsPerCarton(20);
        murukku = productRepository.save(murukku);

        ProductPackSize pack200 = new ProductPackSize();
        pack200.setProduct(murukku);
        pack200.setPackLabel("200 g");
        pack200.setNetWeightGrams(new BigDecimal("200.000"));
        pack200.setPacketsPerCarton(20);
        pack200.setSellingPrice(new BigDecimal("50.00"));
        pack200 = packSizeRepository.save(pack200);

        // Finished Good Inventory Item + Opening 50 packets
        InventoryItem fgMurukku = new InventoryItem();
        fgMurukku.setCode("FG-MRK-200G");
        fgMurukku.setName("Murukku 200 g");
        fgMurukku.setItemType(InventoryItemType.FINISHED_GOOD);
        fgMurukku.setUnitCode("packet");
        fgMurukku.setReorderLevel(new BigDecimal("30.0000"));
        fgMurukku.setProduct(murukku);
        fgMurukku.setPackSize(pack200);
        fgMurukku = inventoryItemRepository.save(fgMurukku);
        inventoryService.ensureBalanceExists(fgMurukku);
        inventoryService.recordReceipt(
                fgMurukku.getId(), new BigDecimal("50.0000"), "packet", new BigDecimal("30.0000"),
                StockTransactionType.OPENING, "OPENING_SEED", fgMurukku.getId(), "OPEN-FG-001",
                LocalDate.now().withDayOfMonth(1), admin, "Section 5 benchmark opening finished stock"
        );

        // Raw & Packaging Materials + Opening Stock
        InventoryItem flour = seedMaterial("RM-FLOUR", "Flour", InventoryItemType.RAW_MATERIAL, "kg",
                new BigDecimal("50.0000"), new BigDecimal("100.0000"), new BigDecimal("42.0000"), admin);
        InventoryItem oil = seedMaterial("RM-OIL", "Cooking oil", InventoryItemType.RAW_MATERIAL, "litre",
                new BigDecimal("15.0000"), new BigDecimal("30.0000"), new BigDecimal("140.0000"), admin);
        InventoryItem spice = seedMaterial("RM-SPICE", "Salt and spice mix", InventoryItemType.RAW_MATERIAL, "kg",
                new BigDecimal("2.0000"), new BigDecimal("5.0000"), new BigDecimal("200.0000"), admin);
        InventoryItem pouch = seedMaterial("PKG-POUCH-200G", "200 g pouch", InventoryItemType.PACKAGING_MATERIAL, "piece",
                new BigDecimal("200.0000"), new BigDecimal("500.0000"), new BigDecimal("2.5000"), admin);
        InventoryItem carton = seedMaterial("PKG-CARTON", "Carton", InventoryItemType.PACKAGING_MATERIAL, "piece",
                new BigDecimal("10.0000"), new BigDecimal("30.0000"), new BigDecimal("15.0000"), admin);

        // BOM v1 for Murukku 200 g: 1 batch = 200 packets
        BillOfMaterials bom = new BillOfMaterials();
        bom.setBomCode("BOM-MRK-200G");
        bom.setProduct(murukku);
        bom.setPackSize(pack200);
        bom.setVersionNumber(1);
        bom.setBatchSize(BigDecimal.ONE);
        bom.setExpectedOutputQty(new BigDecimal("200.0000"));
        bom.setOutputUnitCode("packet");
        bom.setEffectiveDate(LocalDate.now().withDayOfMonth(1));
        bom.applyStatus(BomStatus.ACTIVE);
        bom.setDescription("Section 5 benchmark recipe: 1 batch = 200 packets");
        bom.setNotes("Section 5 benchmark recipe: 1 batch = 200 packets");
        bom.setCreatedBy(admin);
        bom.setUpdatedBy(admin);

        addBomItem(bom, flour, new BigDecimal("40.0000"), "kg", PackagingRule.BOM_PROPORTIONAL);
        addBomItem(bom, oil, new BigDecimal("10.0000"), "litre", PackagingRule.BOM_PROPORTIONAL);
        addBomItem(bom, spice, new BigDecimal("1.2000"), "kg", PackagingRule.BOM_PROPORTIONAL);
        addBomItem(bom, pouch, new BigDecimal("200.0000"), "piece", PackagingRule.UNIT_PACK);
        addBomItem(bom, carton, new BigDecimal("10.0000"), "piece", PackagingRule.OUTER_CARTON);
        bomRepository.save(bom);
    }

    private Customer createCustomer(
            String code, String name, CustomerType type, String gstin,
            String state, String stateCode, String phone, String email,
            BigDecimal creditLimit, User salesman, String line1, String city, String pincode
    ) {
        Customer c = new Customer();
        c.setCode(code);
        c.setName(name);
        c.setCustomerType(type);
        c.setGstin(gstin);
        c.setContactPerson(name + " Purchase Desk");
        c.setBillingAddress(line1);
        c.setShippingAddress(line1);
        c.setCity(city);
        c.setState(state);
        c.setStateCode(stateCode);
        c.setPincode(pincode);
        c.setCountry("India");
        c.setPhone(phone);
        c.setEmail(email);
        c.setPaymentTerms("Net 30");
        c.setCreditLimit(creditLimit);
        c.setAssignedSalesman(salesman);
        Customer saved = customerRepository.save(c);

        CustomerAddress addr = new CustomerAddress();
        addr.setCustomer(saved);
        addr.setAddressType("BILLING");
        addr.setLine1(line1);
        addr.setCity(city);
        addr.setState(state);
        addr.setPincode(pincode);
        addr.setDefault(true);
        addressRepository.save(addr);
        return saved;
    }

    private InventoryItem seedMaterial(
            String code, String name, InventoryItemType type, String unit,
            BigDecimal reorderLevel, BigDecimal openingQty, BigDecimal openingRate, User actor
    ) {
        InventoryItem item = new InventoryItem();
        item.setCode(code);
        item.setName(name);
        item.setItemType(type);
        item.setUnitCode(unit);
        item.setReorderLevel(reorderLevel);
        InventoryItem saved = inventoryItemRepository.save(item);
        inventoryService.ensureBalanceExists(saved);
        inventoryService.recordReceipt(
                saved.getId(), openingQty, unit, openingRate,
                StockTransactionType.OPENING, "OPENING_SEED", saved.getId(), "OPEN-" + code,
                LocalDate.now().withDayOfMonth(1), actor, "Section 5 benchmark opening balance"
        );
        return saved;
    }

    private void addBomItem(BillOfMaterials bom, InventoryItem item, BigDecimal qty, String unit, PackagingRule rule) {
        BomItem bi = new BomItem();
        bi.setBom(bom);
        bi.setInventoryItem(item);
        bi.setItemRole(item.getItemType());
        bi.setStandardQty(qty);
        bi.setBaseQty(qty);
        bi.setUnitCode(unit);
        bi.setPackagingRule(rule);
        bom.getItems().add(bi);
    }
}

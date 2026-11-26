package com.factory.orderaudit.reports;

import com.factory.orderaudit.costing.CostingRecord;
import com.factory.orderaudit.costing.CostingRecordRepository;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.invoice.Invoice;
import com.factory.orderaudit.invoice.InvoiceItem;
import com.factory.orderaudit.invoice.InvoiceRepository;
import com.factory.orderaudit.invoice.InvoiceStatus;
import com.factory.orderaudit.payment.Payment;
import com.factory.orderaudit.payment.PaymentDtos.CustomerReceivableDto;
import com.factory.orderaudit.payment.PaymentRepository;
import com.factory.orderaudit.payment.PaymentService;
import com.factory.orderaudit.production.MaterialIssue;
import com.factory.orderaudit.production.ProductionRun;
import com.factory.orderaudit.production.ProductionRunRepository;
import com.factory.orderaudit.purchase.Purchase;
import com.factory.orderaudit.purchase.PurchaseItem;
import com.factory.orderaudit.purchase.PurchaseRepository;
import com.factory.orderaudit.sales.OrderStatus;
import com.factory.orderaudit.sales.SalesOrder;
import com.factory.orderaudit.sales.SalesOrderRepository;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

import static com.factory.orderaudit.reports.ReportDtos.*;

@Service
@RequiredArgsConstructor
public class ReportService {

    private final InvoiceRepository invoiceRepository;
    private final PurchaseRepository purchaseRepository;
    private final StockBalanceRepository stockBalanceRepository;
    private final StockLedgerRepository stockLedgerRepository;
    private final ProductionRunRepository productionRunRepository;
    private final CostingRecordRepository costingRecordRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;
    private final SalesOrderRepository salesOrderRepository;
    private final UserService userService;

    @Transactional(readOnly = true)
    public DashboardSummaryDto getDashboardSummary(LocalDate fromDate, LocalDate toDate) {
        LocalDate today = LocalDate.now();
        List<SalesOrder> orders = salesOrderRepository.search(null, null, fromDate, toDate);
        long todaysOrders = orders.stream().filter(o -> today.equals(o.getOrderDate())).count();
        long pendingOrders = orders.stream()
                .filter(o -> o.getStatus() == OrderStatus.SUBMITTED || o.getStatus() == OrderStatus.APPROVED)
                .count();

        List<Invoice> invoices = invoiceRepository.search(null, fromDate, toDate).stream()
                .filter(i -> i.getStatus() != InvoiceStatus.CANCELLED)
                .toList();
        BigDecimal totalSales = invoices.stream()
                .map(Invoice::getGrandTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        List<Purchase> purchases = purchaseRepository.search(fromDate, toDate);
        BigDecimal totalPurchases = purchases.stream()
                .filter(p -> p.getStatus() == com.factory.orderaudit.purchase.PurchaseStatus.RECEIVED)
                .map(Purchase::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        List<StockBalance> balances = stockBalanceRepository.searchSummary(null, null);
        BigDecimal rawValue = balances.stream()
                .filter(sb -> sb.getInventoryItem().getItemType() == InventoryItemType.RAW_MATERIAL)
                .map(StockBalance::getTotalValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal fgPackets = balances.stream()
                .filter(sb -> sb.getInventoryItem().getItemType() == InventoryItemType.FINISHED_GOOD)
                .map(StockBalance::getQuantityOnHand)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        List<ProductionRun> runs = productionRunRepository.search(fromDate, toDate).stream()
                .map(r -> productionRunRepository.findDetailedById(r.getId()).orElse(r))
                .toList();

        List<VarianceAlertDto> alerts = new ArrayList<>();
        long yieldAlertCount = 0;
        long consumptionAlertCount = 0;
        for (ProductionRun run : runs) {
            if (run.isYieldAlert()) {
                yieldAlertCount++;
                alerts.add(new VarianceAlertDto(
                        run.getId(),
                        run.getRunNumber(),
                        run.getProduct().getName(),
                        run.getProductionDate(),
                        "YIELD",
                        run.getProduct().getName(),
                        run.getYieldVariancePct(),
                        "Expected " + fmt(run.getExpectedOutputQty()) + ", Actual " + fmt(run.getActualGoodOutput())
                ));
            }
            for (MaterialIssue mi : run.getMaterialIssues()) {
                if (mi.isVarianceFlagged()) {
                    consumptionAlertCount++;
                    alerts.add(new VarianceAlertDto(
                            run.getId(),
                            run.getRunNumber(),
                            run.getProduct().getName(),
                            run.getProductionDate(),
                            "CONSUMPTION",
                            mi.getInventoryItem().getName(),
                            mi.getVariancePct(),
                            "Planned " + fmt(mi.getPlannedQty()) + " " + mi.getUnitCode()
                                    + ", Issued " + fmt(mi.getIssuedQty()) + " " + mi.getUnitCode()
                    ));
                }
            }
        }

        List<CostingRecord> costings = costingRecordRepository.findAllDetailed(fromDate, toDate);
        BigDecimal latestCostPerPacket = costings.isEmpty()
                ? BigDecimal.ZERO
                : costings.getFirst().getCostPerPacket().setScale(2, RoundingMode.HALF_UP);

        BigDecimal outstandingReceivables = invoices.stream()
                .map(Invoice::getOutstandingAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        List<RecentActivityDto> recent = new ArrayList<>();
        orders.stream().limit(4).forEach(o -> recent.add(new RecentActivityDto(
                "ORDER", o.getOrderNumber(), o.getOrderDate(), o.getCustomer().getName(), o.getEstimatedTotal(), o.getStatus().name())));
        runs.stream().limit(4).forEach(r -> recent.add(new RecentActivityDto(
                "PRODUCTION", r.getRunNumber(), r.getProductionDate(), r.getProduct().getName(),
                r.getActualGoodOutput() != null ? r.getActualGoodOutput() : r.getExpectedOutputQty(), r.getStatus().name())));
        purchases.stream().limit(4).forEach(p -> recent.add(new RecentActivityDto(
                "PURCHASE", p.getPurchaseNumber(), p.getPurchaseDate(), p.getSupplier().getName(), p.getTotalAmount(), p.getStatus().name())));

        // Charts backed strictly by persisted data
        Map<String, BigDecimal> salesByDate = new TreeMap<>();
        for (Invoice inv : invoices) {
            String key = inv.getInvoiceDate().toString();
            salesByDate.merge(key, inv.getGrandTotal(), BigDecimal::add);
        }
        List<Map<String, Object>> salesTrend = salesByDate.entrySet().stream()
                .map(e -> Map.<String, Object>of("date", e.getKey(), "sales", e.getValue()))
                .toList();

        Map<String, BigDecimal> valueByType = new LinkedHashMap<>();
        for (StockBalance sb : balances) {
            String type = sb.getInventoryItem().getItemType().name();
            valueByType.merge(type, sb.getTotalValue(), BigDecimal::add);
        }
        List<Map<String, Object>> stockComposition = valueByType.entrySet().stream()
                .map(e -> Map.<String, Object>of("type", e.getKey(), "value", e.getValue()))
                .toList();

        return new DashboardSummaryDto(
                todaysOrders,
                pendingOrders,
                totalSales,
                totalPurchases,
                rawValue,
                fgPackets,
                runs.size(),
                yieldAlertCount,
                consumptionAlertCount,
                latestCostPerPacket,
                outstandingReceivables,
                alerts,
                recent,
                salesTrend,
                stockComposition
        );
    }

    @Transactional(readOnly = true)
    public SalesmanSummaryDto getSalesmanSummary() {
        User currentUser = userService.getCurrentUser();
        List<SalesOrder> orders = salesOrderRepository.search(currentUser.getId(), null, null, null);
        long pending = orders.stream().filter(o -> o.getStatus() == OrderStatus.SUBMITTED || o.getStatus() == OrderStatus.APPROVED).count();
        long dispatched = orders.stream().filter(o -> o.getStatus() == OrderStatus.DISPATCHED).count();
        BigDecimal totalValue = orders.stream()
                .filter(o -> o.getStatus() != OrderStatus.REJECTED)
                .map(SalesOrder::getEstimatedTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        Map<String, BigDecimal> byCustomer = new LinkedHashMap<>();
        Map<String, Long> countByCustomer = new LinkedHashMap<>();
        for (SalesOrder o : orders) {
            if (o.getStatus() == OrderStatus.REJECTED) continue;
            String cname = o.getCustomer().getName();
            byCustomer.merge(cname, o.getEstimatedTotal(), BigDecimal::add);
            countByCustomer.merge(cname, 1L, Long::sum);
        }
        List<Map<String, Object>> custSales = byCustomer.entrySet().stream()
                .map(e -> Map.<String, Object>of(
                        "customerName", e.getKey(),
                        "orderCount", countByCustomer.getOrDefault(e.getKey(), 0L),
                        "totalValue", e.getValue()
                )).toList();

        return new SalesmanSummaryDto(orders.size(), pending, dispatched, totalValue, custSales);
    }

    @Transactional(readOnly = true)
    public ReportTableDto generateReport(String reportKey, LocalDate fromDate, LocalDate toDate) {
        return switch (reportKey.toUpperCase()) {
            case "SALES_REGISTER" -> buildSalesRegister(fromDate, toDate);
            case "CUSTOMER_SALES" -> buildCustomerSales(fromDate, toDate);
            case "PRODUCT_SALES" -> buildProductSales(fromDate, toDate);
            case "GST_SUMMARY" -> buildGstSummary(fromDate, toDate);
            case "PURCHASE_REGISTER" -> buildPurchaseRegister(fromDate, toDate);
            case "RAW_STOCK_SUMMARY" -> buildStockSummary("RAW_STOCK_SUMMARY", "Raw Material Stock Summary", InventoryItemType.RAW_MATERIAL);
            case "PACKAGING_STOCK_SUMMARY" -> buildStockSummary("PACKAGING_STOCK_SUMMARY", "Packaging Material Stock Summary", InventoryItemType.PACKAGING_MATERIAL);
            case "FG_STOCK_SUMMARY" -> buildStockSummary("FG_STOCK_SUMMARY", "Finished Goods Stock Summary", InventoryItemType.FINISHED_GOOD);
            case "STOCK_LEDGER" -> buildStockLedger(fromDate, toDate);
            case "PRODUCTION_REPORT" -> buildProductionReport(fromDate, toDate);
            case "CONSUMPTION_VARIANCE" -> buildConsumptionVariance(fromDate, toDate);
            case "YIELD_WASTAGE" -> buildYieldWastage(fromDate, toDate);
            case "COST_PER_PACKET" -> buildCostPerPacket(fromDate, toDate);
            case "PAYMENTS_COLLECTIONS" -> buildPaymentsCollections(fromDate, toDate);
            case "OUTSTANDING_RECEIVABLES" -> buildOutstandingReceivables(toDate, false);
            case "RECEIVABLES_AGEING" -> buildOutstandingReceivables(toDate, true);
            default -> throw new BusinessException("Unsupported report key: " + reportKey);
        };
    }

    private ReportTableDto buildSalesRegister(LocalDate from, LocalDate to) {
        List<Invoice> invoices = invoiceRepository.search(null, from, to);
        List<List<String>> rows = new ArrayList<>();
        BigDecimal taxable = BigDecimal.ZERO, cgst = BigDecimal.ZERO, sgst = BigDecimal.ZERO, igst = BigDecimal.ZERO, grand = BigDecimal.ZERO;
        for (Invoice i : invoices) {
            rows.add(List.of(
                    i.getInvoiceNumber(), i.getInvoiceDate().toString(), i.getCustomer().getName(),
                    i.getPlaceOfSupply(), i.getTaxableTotal().toString(), i.getCgstTotal().toString(),
                    i.getSgstTotal().toString(), i.getIgstTotal().toString(), i.getGrandTotal().toString(), i.getStatus().name()
            ));
            if (i.getStatus() != InvoiceStatus.CANCELLED) {
                taxable = taxable.add(i.getTaxableTotal());
                cgst = cgst.add(i.getCgstTotal());
                sgst = sgst.add(i.getSgstTotal());
                igst = igst.add(i.getIgstTotal());
                grand = grand.add(i.getGrandTotal());
            }
        }
        return new ReportTableDto("SALES_REGISTER", "Sales Register", "GST Tax Invoices",
                List.of("Invoice No", "Date", "Customer", "Place of Supply", "Taxable", "CGST", "SGST", "IGST", "Grand Total", "Status"),
                rows, Map.of("taxable", taxable, "cgst", cgst, "sgst", sgst, "igst", igst, "grandTotal", grand));
    }

    private ReportTableDto buildCustomerSales(LocalDate from, LocalDate to) {
        List<Invoice> invoices = invoiceRepository.search(null, from, to).stream()
                .filter(i -> i.getStatus() != InvoiceStatus.CANCELLED).toList();
        Map<String, BigDecimal[]> agg = new LinkedHashMap<>();
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Invoice i : invoices) {
            String key = i.getCustomer().getName() + " (" + i.getPlaceOfSupply() + ")";
            counts.merge(key, 1L, Long::sum);
            BigDecimal[] arr = agg.computeIfAbsent(key, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
            arr[0] = arr[0].add(i.getTaxableTotal());
            arr[1] = arr[1].add(i.getCgstTotal().add(i.getSgstTotal()).add(i.getIgstTotal()));
            arr[2] = arr[2].add(i.getGrandTotal());
        }
        List<List<String>> rows = agg.entrySet().stream().map(e -> List.of(
                e.getKey(), String.valueOf(counts.get(e.getKey())),
                e.getValue()[0].toString(), e.getValue()[1].toString(), e.getValue()[2].toString()
        )).toList();
        return new ReportTableDto("CUSTOMER_SALES", "Customer-wise Sales", "Aggregated by customer",
                List.of("Customer", "Invoices", "Taxable Value", "Total Tax", "Invoice Total"), rows, Map.of());
    }

    private ReportTableDto buildProductSales(LocalDate from, LocalDate to) {
        List<Invoice> invoices = invoiceRepository.search(null, from, to).stream()
                .filter(i -> i.getStatus() != InvoiceStatus.CANCELLED).toList();
        Map<String, BigDecimal[]> agg = new LinkedHashMap<>();
        for (Invoice i : invoices) {
            for (InvoiceItem item : i.getItems()) {
                String key = item.getProduct().getSku() + " - " + item.getDescription();
                BigDecimal[] arr = agg.computeIfAbsent(key, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
                arr[0] = arr[0].add(item.getQuantity());
                arr[1] = arr[1].add(item.getTaxableValue());
                arr[2] = arr[2].add(item.getLineTotal());
            }
        }
        List<List<String>> rows = agg.entrySet().stream().map(e -> List.of(
                e.getKey(), fmt(e.getValue()[0]), e.getValue()[1].toString(), e.getValue()[2].toString()
        )).toList();
        return new ReportTableDto("PRODUCT_SALES", "Product-wise Sales", "Aggregated by SKU",
                List.of("Product", "Qty Sold", "Taxable Value", "Total Incl. GST"), rows, Map.of());
    }

    private ReportTableDto buildGstSummary(LocalDate from, LocalDate to) {
        List<Invoice> invoices = invoiceRepository.search(null, from, to).stream()
                .filter(i -> i.getStatus() != InvoiceStatus.CANCELLED).toList();
        Map<String, BigDecimal[]> buckets = new LinkedHashMap<>();
        for (Invoice i : invoices) {
            String supplyType = i.isInterState() ? "Inter-State (GSTR-1 B2B/B2CL IGST)" : "Intra-State (GSTR-1 CGST+SGST)";
            String regType = (i.getCustomerGstin() != null && !i.getCustomerGstin().isBlank()) ? "Registered (B2B)" : "Unregistered (B2C)";
            String key = supplyType + " | " + regType;
            BigDecimal[] arr = buckets.computeIfAbsent(key, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
            arr[0] = arr[0].add(i.getTaxableTotal());
            arr[1] = arr[1].add(i.getCgstTotal());
            arr[2] = arr[2].add(i.getSgstTotal());
            arr[3] = arr[3].add(i.getIgstTotal());
            arr[4] = arr[4].add(i.getGrandTotal());
        }
        List<List<String>> rows = buckets.entrySet().stream().map(e -> List.of(
                e.getKey(), e.getValue()[0].toString(), e.getValue()[1].toString(),
                e.getValue()[2].toString(), e.getValue()[3].toString(), e.getValue()[4].toString()
        )).toList();
        return new ReportTableDto("GST_SUMMARY", "GST Outward Supplies Summary (GSTR-1 / GSTR-3B Mapping)",
                "Internal audit summary mapped to GSTR-1 / GSTR-3B Table 3.1(a) categories (not an official GSTN filing)",
                List.of("Supply Category", "Taxable Value", "CGST", "SGST", "IGST", "Invoice Total"), rows, Map.of());
    }

    private ReportTableDto buildPurchaseRegister(LocalDate from, LocalDate to) {
        List<Purchase> purchases = purchaseRepository.search(from, to);
        List<List<String>> rows = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Purchase p : purchases) {
            String itemsDesc = p.getItems().stream()
                    .map(pi -> pi.getInventoryItem().getName() + " (" + fmt(pi.getQuantity()) + " " + pi.getUnitCode() + " @ " + fmt(pi.getUnitRate()) + ")")
                    .reduce((a, b) -> a + "; " + b).orElse("-");
            rows.add(List.of(p.getPurchaseNumber(), p.getPurchaseDate().toString(), p.getSupplier().getName(),
                    itemsDesc, p.getSubtotal().toString(), p.getTaxAmount().toString(), p.getTotalAmount().toString(), p.getStatus().name()));
            total = total.add(p.getTotalAmount());
        }
        return new ReportTableDto("PURCHASE_REGISTER", "Purchase Register", "Raw & packaging material purchases",
                List.of("PO Number", "Date", "Supplier", "Items", "Subtotal", "Tax", "Total", "Status"),
                rows, Map.of("totalPurchases", total));
    }

    private ReportTableDto buildStockSummary(String key, String title, InventoryItemType type) {
        List<StockBalance> balances = stockBalanceRepository.searchSummary(type, null);
        List<List<String>> rows = balances.stream().map(sb -> List.of(
                sb.getInventoryItem().getCode(),
                sb.getInventoryItem().getName(),
                sb.getInventoryItem().getUnitCode(),
                fmt(sb.getQuantityOnHand()),
                fmt(sb.getAvgUnitCost()),
                sb.getTotalValue().toString(),
                fmt(sb.getInventoryItem().getReorderLevel()),
                sb.getQuantityOnHand().compareTo(sb.getInventoryItem().getReorderLevel()) <= 0 ? "LOW" : "OK"
        )).toList();
        BigDecimal totalVal = balances.stream().map(StockBalance::getTotalValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ReportTableDto(key, title, "Ledger-reconciled closing balances (Weighted Average)",
                List.of("Code", "Item", "Unit", "Closing Qty", "Avg Cost", "Total Value", "Reorder Level", "Status"),
                rows, Map.of("totalValue", totalVal));
    }

    private ReportTableDto buildStockLedger(LocalDate from, LocalDate to) {
        List<StockLedger> entries = stockLedgerRepository.findAllForReport(null, from, to);
        List<List<String>> rows = entries.stream().map(sl -> List.of(
                sl.getTransactionDate().toString(),
                sl.getInventoryItem().getName(),
                sl.getTransactionType().name(),
                sl.getQuantityDelta().toPlainString(),
                fmt(sl.getBalanceAfter()),
                sl.getUnitCode(),
                fmt(sl.getUnitCost()),
                sl.getTotalCost().toString(),
                sl.getSourceDocType() + " #" + sl.getSourceDocNumber()
        )).toList();
        return new ReportTableDto("STOCK_LEDGER", "Stock Ledger", "Immutable source-linked inventory movements",
                List.of("Date", "Item", "Transaction Type", "Qty Delta", "Balance After", "Unit", "Unit Cost", "Total Cost", "Source Document"),
                rows, Map.of("movements", entries.size()));
    }

    private ReportTableDto buildProductionReport(LocalDate from, LocalDate to) {
        List<ProductionRun> runs = productionRunRepository.search(from, to).stream()
                .map(r -> productionRunRepository.findDetailedById(r.getId()).orElse(r)).toList();
        List<List<String>> rows = runs.stream().map(r -> List.of(
                r.getRunNumber(), r.getProductionDate().toString(), r.getProduct().getName(),
                "v" + r.getBom().getVersionNumber(), fmt(r.getBatchSize()), fmt(r.getExpectedOutputQty()),
                r.getActualGoodOutput() != null ? fmt(r.getActualGoodOutput()) : "-",
                r.getYieldVariancePct() != null ? r.getYieldVariancePct() + "%" : "-",
                r.getStatus().name()
        )).toList();
        return new ReportTableDto("PRODUCTION_REPORT", "Production Report", "All production runs and output summary",
                List.of("Run No", "Date", "Product", "BOM", "Batches", "Expected", "Actual Good", "Yield Var %", "Status"),
                rows, Map.of("runs", runs.size()));
    }

    private ReportTableDto buildConsumptionVariance(LocalDate from, LocalDate to) {
        List<ProductionRun> runs = productionRunRepository.search(from, to).stream()
                .map(r -> productionRunRepository.findDetailedById(r.getId()).orElse(r)).toList();
        List<List<String>> rows = new ArrayList<>();
        for (ProductionRun r : runs) {
            for (MaterialIssue mi : r.getMaterialIssues()) {
                rows.add(List.of(
                        r.getRunNumber(), r.getProductionDate().toString(), r.getProduct().getName(),
                        mi.getInventoryItem().getName(), mi.getItemRole().name(), mi.getUnitCode(),
                        fmt(mi.getPlannedQty()), fmt(mi.getIssuedQty()), fmt(mi.getVarianceQty()),
                        mi.getVariancePct() + "%", mi.isVarianceFlagged() ? "FLAGGED" : "OK"
                ));
            }
        }
        return new ReportTableDto("CONSUMPTION_VARIANCE", "Planned vs Actual Consumption", "BOM variance against 3% tolerance",
                List.of("Run No", "Date", "Product", "Material", "Role", "Unit", "Planned", "Actual", "Diff", "Var %", "Alert"),
                rows, Map.of());
    }

    private ReportTableDto buildYieldWastage(LocalDate from, LocalDate to) {
        List<ProductionRun> runs = productionRunRepository.search(from, to).stream()
                .map(r -> productionRunRepository.findDetailedById(r.getId()).orElse(r)).toList();
        List<List<String>> rows = runs.stream().map(r -> List.of(
                r.getRunNumber(), r.getProductionDate().toString(), r.getProduct().getName(),
                fmt(r.getExpectedOutputQty()),
                r.getActualGoodOutput() != null ? fmt(r.getActualGoodOutput()) : "0",
                fmt(r.getDamagedOutputQty()),
                fmt(r.getRawMaterialWastageQty()),
                fmt(r.getDamagedPackagingQty()),
                fmt(r.getCartonsUsed()),
                r.getYieldVariancePct() != null ? r.getYieldVariancePct() + "%" : "-",
                r.isYieldAlert() ? "FLAGGED" : "OK"
        )).toList();
        return new ReportTableDto("YIELD_WASTAGE", "Production Yield & Wastage", "Good output vs yield loss, raw wastage & packaging wastage",
                List.of("Run No", "Date", "Product", "Expected", "Good Output", "Damaged FG", "Raw Waste", "Damaged Pouches", "Cartons Used", "Yield Var %", "Alert"),
                rows, Map.of());
    }

    private ReportTableDto buildCostPerPacket(LocalDate from, LocalDate to) {
        List<CostingRecord> list = costingRecordRepository.findAllDetailed(from, to);
        List<List<String>> rows = list.stream().map(cr -> List.of(
                cr.getProductionRun().getRunNumber(),
                cr.getProductionRun().getProductionDate().toString(),
                cr.getProductionRun().getProduct().getName(),
                cr.getRawMaterialCost().toString(),
                cr.getPackagingCost().toString(),
                cr.getLabourCost().toString(),
                cr.getGasPowerCost().toString(),
                cr.getTotalProductionCost().toString(),
                fmt(cr.getGoodOutputQty()),
                cr.getCostPerPacket().setScale(2, RoundingMode.HALF_UP).toString(),
                cr.getSellingPricePerPacket().toString(),
                cr.getEstimatedMarginPerPacket().setScale(2, RoundingMode.HALF_UP).toString() + " (" + cr.getEstimatedMarginPct() + "%)"
        )).toList();
        return new ReportTableDto("COST_PER_PACKET", "Cost per Packet & Estimated Margin", "Weighted average valuation + direct run overhead allocation",
                List.of("Run No", "Date", "Product", "Raw Mat", "Packaging", "Labour", "Gas/Power", "Total Cost", "Good Pkts", "Cost/Pkt", "Selling Price (Ex-Tax)", "Est. Margin"),
                rows, Map.of());
    }

    private ReportTableDto buildPaymentsCollections(LocalDate from, LocalDate to) {
        List<Payment> payments = paymentRepository.search(null, from, to);
        List<List<String>> rows = payments.stream().map(p -> List.of(
                p.getPaymentNumber(), p.getPaymentDate().toString(), p.getCustomer().getName(),
                p.getPaymentMode(), p.getReferenceNumber() != null ? p.getReferenceNumber() : "-",
                p.getAmount().toString(),
                p.getAllocations().stream().map(a -> a.getInvoice().getInvoiceNumber() + ": " + a.getAllocatedAmount())
                        .reduce((a, b) -> a + "; " + b).orElse("Unallocated")
        )).toList();
        BigDecimal total = payments.stream().map(Payment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ReportTableDto("PAYMENTS_COLLECTIONS", "Payments & Collections", "Customer receipts and invoice allocations",
                List.of("Payment No", "Date", "Customer", "Mode", "Reference", "Amount", "Allocated Invoices"),
                rows, Map.of("totalCollected", total));
    }

    private ReportTableDto buildOutstandingReceivables(LocalDate asOfDate, boolean ageing) {
        List<CustomerReceivableDto> list = paymentService.getReceivablesAgeing(asOfDate);
        List<List<String>> rows = list.stream().map(r -> ageing
                ? List.of(r.customerName(), r.customerType(), r.totalInvoiced().toString(), r.totalPaid().toString(),
                        r.outstandingBalance().toString(), r.bucket0To30().toString(), r.bucket31To60().toString(),
                        r.bucket61To90().toString(), r.bucket90Plus().toString())
                : List.of(r.customerName(), r.customerType(), r.totalInvoiced().toString(), r.totalPaid().toString(),
                        r.totalCreditNotes().toString(), r.outstandingBalance().toString())
        ).toList();
        BigDecimal totalDue = list.stream().map(CustomerReceivableDto::outstandingBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (ageing) {
            return new ReportTableDto("RECEIVABLES_AGEING", "Receivables Ageing", "Customer dues by ageing bucket",
                    List.of("Customer", "Type", "Invoiced", "Paid", "Outstanding", "0-30 Days", "31-60 Days", "61-90 Days", "90+ Days"),
                    rows, Map.of("totalOutstanding", totalDue));
        }
        return new ReportTableDto("OUTSTANDING_RECEIVABLES", "Outstanding Receivables", "Customer-wise receivable balances",
                List.of("Customer", "Type", "Invoiced", "Paid", "Credit Notes", "Outstanding Balance"),
                rows, Map.of("totalOutstanding", totalDue));
    }

    private String fmt(BigDecimal val) {
        if (val == null) return "0";
        return val.stripTrailingZeros().toPlainString();
    }
}

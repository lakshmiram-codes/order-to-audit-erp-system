package com.factory.orderaudit.reports;

import com.factory.orderaudit.costing.CostingRecord;
import com.factory.orderaudit.costing.CostingRecordRepository;
import com.factory.orderaudit.costing.CostingStatus;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.invoice.CreditNote;
import com.factory.orderaudit.invoice.CreditNoteRepository;
import com.factory.orderaudit.invoice.Invoice;
import com.factory.orderaudit.invoice.InvoiceItem;
import com.factory.orderaudit.invoice.InvoiceRepository;
import com.factory.orderaudit.payment.Payment;
import com.factory.orderaudit.payment.PaymentDtos.CustomerReceivableDto;
import com.factory.orderaudit.payment.PaymentDtos.InvoiceAgeingDto;
import com.factory.orderaudit.payment.PaymentRepository;
import com.factory.orderaudit.payment.PaymentService;
import com.factory.orderaudit.payment.PaymentStatus;
import com.factory.orderaudit.production.MaterialIssue;
import com.factory.orderaudit.production.ProductionRun;
import com.factory.orderaudit.production.ProductionRunRepository;
import com.factory.orderaudit.purchase.Purchase;
import com.factory.orderaudit.purchase.PurchaseRepository;
import com.factory.orderaudit.purchase.PurchaseStatus;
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
import java.time.YearMonth;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.factory.orderaudit.reports.ReportDtos.*;

@Service
@RequiredArgsConstructor
public class ReportService {

    private static final Pattern FY_PATTERN = Pattern.compile("^(\\d{4})-(\\d{2})$");

    private final InvoiceRepository invoiceRepository;
    private final CreditNoteRepository creditNoteRepository;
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
        YearMonth currentMonth = YearMonth.from(today);
        LocalDate monthStart = currentMonth.atDay(1);
        LocalDate monthEnd = currentMonth.atEndOfMonth();

        List<SalesOrder> orders = salesOrderRepository.search(null, null, fromDate, toDate);
        long todaysOrders = orders.stream().filter(o -> today.equals(o.getOrderDate())).count();
        long pendingOrders = orders.stream()
                .filter(o -> o.getStatus() == OrderStatus.SUBMITTED || o.getStatus() == OrderStatus.APPROVED)
                .count();

        List<Invoice> allInvoicesInRange = invoiceRepository.search(null, fromDate, toDate);
        List<CreditNote> creditNotesInRange = creditNoteRepository.search(fromDate, toDate);

        BigDecimal grossSales = allInvoicesInRange.stream()
                .map(Invoice::getGrandTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCnAmount = creditNotesInRange.stream()
                .map(CreditNote::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalSales = grossSales.subtract(totalCnAmount).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        BigDecimal grossTaxable = allInvoicesInRange.stream()
                .map(Invoice::getTaxableTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cnTaxable = creditNotesInRange.stream()
                .map(CreditNote::getTaxableAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal netTaxableSales = grossTaxable.subtract(cnTaxable).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        // Monthly sales (either within selected window if provided, or current calendar month)
        BigDecimal monthlySales = allInvoicesInRange.stream()
                .filter(i -> fromDate != null || toDate != null || (!i.getInvoiceDate().isBefore(monthStart) && !i.getInvoiceDate().isAfter(monthEnd)))
                .map(Invoice::getGrandTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .subtract(creditNotesInRange.stream()
                        .filter(cn -> fromDate != null || toDate != null || (!cn.getCreditDate().isBefore(monthStart) && !cn.getCreditDate().isAfter(monthEnd)))
                        .map(CreditNote::getAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                .max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);

        List<Purchase> purchases = purchaseRepository.search(fromDate, toDate).stream()
                .filter(p -> p.getStatus() == PurchaseStatus.RECEIVED)
                .toList();
        BigDecimal totalPurchases = purchases.stream()
                .map(Purchase::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal monthlyPurchases = purchases.stream()
                .filter(p -> fromDate != null || toDate != null || (!p.getPurchaseDate().isBefore(monthStart) && !p.getPurchaseDate().isAfter(monthEnd)))
                .map(Purchase::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        List<Payment> activePayments = paymentRepository.search(null, fromDate, toDate).stream()
                .filter(p -> p.getStatus() == PaymentStatus.RECORDED)
                .toList();
        BigDecimal totalCollections = activePayments.stream()
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal monthlyCollections = activePayments.stream()
                .filter(p -> fromDate != null || toDate != null || (!p.getPaymentDate().isBefore(monthStart) && !p.getPaymentDate().isAfter(monthEnd)))
                .map(Payment::getAmount)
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
        long lowStockAlertCount = stockBalanceRepository.findLowStockItems().size();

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

        List<CostingRecord> allCostings = costingRecordRepository.findAllDetailed(null, null);
        List<CostingRecord> periodCostings = costingRecordRepository.findAllDetailed(fromDate, toDate);
        BigDecimal latestCostPerPacket = periodCostings.isEmpty()
                ? BigDecimal.ZERO
                : periodCostings.getFirst().getCostPerPacket().setScale(2, RoundingMode.HALF_UP);

        long finalizedCostingCount = periodCostings.stream()
                .filter(c -> c.getStatus() == CostingStatus.FINALIZED).count();
        long provisionalCostingCount = periodCostings.stream()
                .filter(c -> c.getStatus() != CostingStatus.FINALIZED).count();
        BigDecimal avgCostVariancePct = periodCostings.isEmpty()
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : periodCostings.stream()
                        .map(CostingRecord::getCostVariancePct)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(BigDecimal.valueOf(periodCostings.size()), 2, RoundingMode.HALF_UP);

        // Gross margin from matched cost/packet or FG balance average unit cost
        Map<Long, BigDecimal> latestProductUnitCost = new HashMap<>();
        for (CostingRecord cr : allCostings) {
            if (cr.getCostPerPacket().compareTo(BigDecimal.ZERO) > 0) {
                latestProductUnitCost.putIfAbsent(cr.getProductionRun().getProduct().getId(), cr.getCostPerPacket());
            }
        }
        Map<Long, BigDecimal> fgAvgCostByProduct = new HashMap<>();
        for (StockBalance sb : balances) {
            if (sb.getInventoryItem().getItemType() == InventoryItemType.FINISHED_GOOD
                    && sb.getInventoryItem().getProduct() != null
                    && sb.getAvgUnitCost().compareTo(BigDecimal.ZERO) > 0) {
                fgAvgCostByProduct.putIfAbsent(sb.getInventoryItem().getProduct().getId(), sb.getAvgUnitCost());
            }
        }

        Map<Long, BigDecimal> cnTotalByInvoice = new HashMap<>();
        for (CreditNote cn : creditNotesInRange) {
            cnTotalByInvoice.merge(cn.getInvoice().getId(), cn.getAmount(), BigDecimal::add);
        }

        BigDecimal estimatedCogs = BigDecimal.ZERO;
        for (Invoice inv : allInvoicesInRange) {
            BigDecimal cnAmt = cnTotalByInvoice.getOrDefault(inv.getId(), BigDecimal.ZERO);
            BigDecimal netRatio = inv.getGrandTotal().compareTo(BigDecimal.ZERO) > 0
                    ? inv.getGrandTotal().subtract(cnAmt).max(BigDecimal.ZERO)
                            .divide(inv.getGrandTotal(), 6, RoundingMode.HALF_UP)
                    : BigDecimal.ONE;
            for (InvoiceItem ii : inv.getItems()) {
                Long pid = ii.getProduct().getId();
                BigDecimal unitCost = latestProductUnitCost.getOrDefault(
                        pid, fgAvgCostByProduct.getOrDefault(pid, BigDecimal.ZERO));
                estimatedCogs = estimatedCogs.add(ii.getQuantity().multiply(unitCost).multiply(netRatio));
            }
        }
        estimatedCogs = estimatedCogs.setScale(2, RoundingMode.HALF_UP);
        BigDecimal grossMargin = netTaxableSales.subtract(estimatedCogs).setScale(2, RoundingMode.HALF_UP);
        BigDecimal grossMarginPct = netTaxableSales.compareTo(BigDecimal.ZERO) > 0
                ? grossMargin.multiply(new BigDecimal("100")).divide(netTaxableSales, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        // Accurate Receivables & Ageing based on Due Dates, Reversals & Credit Notes
        LocalDate ageingAsOf = toDate != null ? toDate : today;
        List<CustomerReceivableDto> custReceivables = paymentService.getReceivablesAgeing(ageingAsOf);
        List<InvoiceAgeingDto> invAgeing = paymentService.getInvoiceReceivablesAgeing(ageingAsOf, null);
        BigDecimal outstandingReceivables = custReceivables.stream()
                .map(CustomerReceivableDto::outstandingBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal overdueReceivables = custReceivables.stream()
                .map(CustomerReceivableDto::overdueBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal unallocatedAdvances = custReceivables.stream()
                .map(CustomerReceivableDto::unallocatedAdvance)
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

        // Daily Sales Trend (net of credit notes on matching dates)
        Map<String, BigDecimal> salesByDate = new TreeMap<>();
        for (Invoice inv : allInvoicesInRange) {
            salesByDate.merge(inv.getInvoiceDate().toString(), inv.getGrandTotal(), BigDecimal::add);
        }
        for (CreditNote cn : creditNotesInRange) {
            salesByDate.merge(cn.getCreditDate().toString(), cn.getAmount().negate(), BigDecimal::add);
        }
        List<Map<String, Object>> salesTrend = salesByDate.entrySet().stream()
                .map(e -> Map.<String, Object>of("date", e.getKey(), "sales", e.getValue().max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)))
                .toList();

        // Monthly Sales, Credit Notes, Purchases, and Collections Trends
        Set<String> allMonths = new TreeSet<>();
        Map<String, BigDecimal> monthGrossSales = new TreeMap<>();
        Map<String, BigDecimal> monthCn = new TreeMap<>();
        Map<String, BigDecimal> monthCollections = new TreeMap<>();
        Map<String, BigDecimal> monthPurchases = new TreeMap<>();

        for (Invoice inv : allInvoicesInRange) {
            String m = YearMonth.from(inv.getInvoiceDate()).toString();
            allMonths.add(m);
            monthGrossSales.merge(m, inv.getGrandTotal(), BigDecimal::add);
        }
        for (CreditNote cn : creditNotesInRange) {
            String m = YearMonth.from(cn.getCreditDate()).toString();
            allMonths.add(m);
            monthCn.merge(m, cn.getAmount(), BigDecimal::add);
        }
        for (Payment pay : activePayments) {
            String m = YearMonth.from(pay.getPaymentDate()).toString();
            allMonths.add(m);
            monthCollections.merge(m, pay.getAmount(), BigDecimal::add);
        }
        for (Purchase pur : purchases) {
            String m = YearMonth.from(pur.getPurchaseDate()).toString();
            allMonths.add(m);
            monthPurchases.merge(m, pur.getTotalAmount(), BigDecimal::add);
        }

        List<Map<String, Object>> monthlySalesTrend = allMonths.stream().map(m -> {
            BigDecimal g = monthGrossSales.getOrDefault(m, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal c = monthCn.getOrDefault(m, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal n = g.subtract(c).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            return Map.<String, Object>of("month", m, "sales", g, "creditNotes", c, "netSales", n);
        }).toList();

        List<Map<String, Object>> monthlyCollectionTrend = allMonths.stream().map(m -> Map.<String, Object>of(
                "month", m,
                "collections", monthCollections.getOrDefault(m, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        )).toList();

        List<Map<String, Object>> salesVsPurchases = allMonths.stream().map(m -> {
            BigDecimal netS = monthGrossSales.getOrDefault(m, BigDecimal.ZERO)
                    .subtract(monthCn.getOrDefault(m, BigDecimal.ZERO))
                    .max(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal pur = monthPurchases.getOrDefault(m, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            return Map.<String, Object>of("month", m, "sales", netS, "purchases", pur);
        }).toList();

        // Product-wise Sales (net of invoice credit note proportion)
        Map<String, BigDecimal> prodQty = new LinkedHashMap<>();
        Map<String, BigDecimal> prodNetSales = new LinkedHashMap<>();
        for (Invoice inv : allInvoicesInRange) {
            BigDecimal cnAmt = cnTotalByInvoice.getOrDefault(inv.getId(), BigDecimal.ZERO);
            BigDecimal netRatio = inv.getGrandTotal().compareTo(BigDecimal.ZERO) > 0
                    ? inv.getGrandTotal().subtract(cnAmt).max(BigDecimal.ZERO).divide(inv.getGrandTotal(), 6, RoundingMode.HALF_UP)
                    : BigDecimal.ONE;
            for (InvoiceItem ii : inv.getItems()) {
                String pname = ii.getProduct().getName();
                prodQty.merge(pname, ii.getQuantity(), BigDecimal::add);
                prodNetSales.merge(pname, ii.getLineTotal().multiply(netRatio), BigDecimal::add);
            }
        }
        List<Map<String, Object>> productWiseSales = prodNetSales.entrySet().stream()
                .map(e -> Map.<String, Object>of(
                        "productName", e.getKey(),
                        "quantity", prodQty.getOrDefault(e.getKey(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP),
                        "netSales", e.getValue().setScale(2, RoundingMode.HALF_UP)))
                .toList();

        // Receivables Ageing Chart
        BigDecimal ageCur = invAgeing.stream().map(InvoiceAgeingDto::currentNotDue).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal age1_30 = invAgeing.stream().map(InvoiceAgeingDto::days1To30).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal age31_60 = invAgeing.stream().map(InvoiceAgeingDto::days31To60).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal age61_90 = invAgeing.stream().map(InvoiceAgeingDto::days61To90).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal age90Plus = invAgeing.stream().map(InvoiceAgeingDto::days90Plus).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        List<Map<String, Object>> receivablesAgeingChart = List.of(
                Map.of("bucket", "Current (Not Due)", "amount", ageCur),
                Map.of("bucket", "1-30 Overdue", "amount", age1_30),
                Map.of("bucket", "31-60 Overdue", "amount", age31_60),
                Map.of("bucket", "61-90 Overdue", "amount", age61_90),
                Map.of("bucket", "90+ Overdue", "amount", age90Plus)
        );

        // Planned vs Actual Production & Cost Breakdown
        List<Map<String, Object>> plannedVsActualProduction = periodCostings.stream().map(cr -> Map.<String, Object>of(
                "runNumber", cr.getProductionRun().getRunNumber(),
                "productName", cr.getProductionRun().getProduct().getName(),
                "plannedCost", cr.getPlannedProductionCost(),
                "actualCost", cr.getTotalProductionCost(),
                "variancePct", cr.getCostVariancePct(),
                "expectedQty", cr.getProductionRun().getExpectedOutputQty(),
                "actualGoodQty", cr.getGoodOutputQty()
        )).toList();

        BigDecimal totRawCost = periodCostings.stream().map(CostingRecord::getRawMaterialCost).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totPkgCost = periodCostings.stream().map(CostingRecord::getPackagingCost).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totLabCost = periodCostings.stream().map(CostingRecord::getLabourCost).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totGasCost = periodCostings.stream().map(CostingRecord::getGasPowerCost).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totOtherCost = periodCostings.stream().map(CostingRecord::getOtherOverheadCost).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        List<Map<String, Object>> productionCostBreakdown = List.of(
                Map.of("category", "Raw Material", "amount", totRawCost),
                Map.of("category", "Packaging", "amount", totPkgCost),
                Map.of("category", "Labour", "amount", totLabCost),
                Map.of("category", "Gas & Power", "amount", totGasCost),
                Map.of("category", "Other Overheads", "amount", totOtherCost)
        );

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
                monthlySales,
                totalPurchases,
                monthlyPurchases,
                totalCollections,
                monthlyCollections,
                grossMargin,
                grossMarginPct,
                rawValue,
                fgPackets,
                lowStockAlertCount,
                runs.size(),
                yieldAlertCount,
                consumptionAlertCount,
                finalizedCostingCount,
                provisionalCostingCount,
                avgCostVariancePct,
                latestCostPerPacket,
                outstandingReceivables,
                overdueReceivables,
                unallocatedAdvances,
                alerts,
                recent,
                salesTrend,
                monthlySalesTrend,
                monthlyCollectionTrend,
                salesVsPurchases,
                productWiseSales,
                receivablesAgeingChart,
                plannedVsActualProduction,
                productionCostBreakdown,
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
                .filter(o -> o.getStatus() != OrderStatus.REJECTED && o.getStatus() != OrderStatus.CANCELLED)
                .map(SalesOrder::getEstimatedTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        Map<String, BigDecimal> byCustomer = new LinkedHashMap<>();
        Map<String, Long> countByCustomer = new LinkedHashMap<>();
        for (SalesOrder o : orders) {
            if (o.getStatus() == OrderStatus.REJECTED || o.getStatus() == OrderStatus.CANCELLED) continue;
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
        return generateReport(reportKey, new ReportFilter(fromDate, toDate, null, null, null, null, null));
    }

    @Transactional(readOnly = true)
    public ReportTableDto generateReport(String reportKey, ReportFilter rawFilter) {
        ReportFilter filter = resolveEffectiveFilter(rawFilter);
        return switch (reportKey.toUpperCase()) {
            case "SALES_REGISTER" -> buildSalesRegister(filter);
            case "CUSTOMER_SALES" -> buildCustomerSales(filter);
            case "PRODUCT_SALES" -> buildProductSales(filter);
            case "GST_SUMMARY" -> buildGstSummary(filter);
            case "PURCHASE_REGISTER" -> buildPurchaseRegister(filter);
            case "RAW_STOCK_SUMMARY" -> buildStockSummary("RAW_STOCK_SUMMARY", "Raw Material Closing Stock Balances", InventoryItemType.RAW_MATERIAL, filter);
            case "PACKAGING_STOCK_SUMMARY" -> buildStockSummary("PACKAGING_STOCK_SUMMARY", "Packaging Material Closing Stock Balances", InventoryItemType.PACKAGING_MATERIAL, filter);
            case "FG_STOCK_SUMMARY" -> buildStockSummary("FG_STOCK_SUMMARY", "Finished Goods Closing Stock Balances", InventoryItemType.FINISHED_GOOD, filter);
            case "STOCK_LEDGER" -> buildStockLedger(filter);
            case "PRODUCTION_REPORT" -> buildProductionReport(filter);
            case "CONSUMPTION_VARIANCE" -> buildConsumptionVariance(filter);
            case "YIELD_WASTAGE" -> buildYieldWastage(filter);
            case "COST_PER_PACKET" -> buildCostPerPacket(filter);
            case "PAYMENTS_COLLECTIONS" -> buildPaymentsCollections(filter);
            case "OUTSTANDING_RECEIVABLES" -> buildOutstandingReceivables(filter, false);
            case "RECEIVABLES_AGEING" -> buildOutstandingReceivables(filter, true);
            default -> throw new BusinessException("Unsupported report key: " + reportKey);
        };
    }

    private ReportFilter resolveEffectiveFilter(ReportFilter f) {
        if (f == null) {
            return new ReportFilter(null, null, null, null, null, null, null);
        }
        LocalDate from = f.fromDate();
        LocalDate to = f.toDate();

        if (f.financialYear() != null && !f.financialYear().isBlank()) {
            Matcher m = FY_PATTERN.matcher(f.financialYear().trim());
            if (!m.matches()) {
                throw new BusinessException("Invalid financialYear format (expected YYYY-YY, e.g. 2026-27)");
            }
            int startYear = Integer.parseInt(m.group(1));
            LocalDate fyStart = LocalDate.of(startYear, 4, 1);
            LocalDate fyEnd = LocalDate.of(startYear + 1, 3, 31);
            from = from == null || from.isBefore(fyStart) ? fyStart : from;
            to = to == null || to.isAfter(fyEnd) ? fyEnd : to;
        }

        if (f.month() != null && !f.month().isBlank()) {
            try {
                YearMonth ym = YearMonth.parse(f.month().trim());
                LocalDate mStart = ym.atDay(1);
                LocalDate mEnd = ym.atEndOfMonth();
                from = from == null || from.isBefore(mStart) ? mStart : from;
                to = to == null || to.isAfter(mEnd) ? mEnd : to;
            } catch (Exception ex) {
                throw new BusinessException("Invalid month format (expected YYYY-MM, e.g. 2026-11)");
            }
        }

        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException("fromDate cannot be after toDate");
        }
        return new ReportFilter(from, to, f.customerId(), f.supplierId(), f.productId(),
                f.month(), f.financialYear());
    }

    private List<Invoice> filterInvoices(ReportFilter filter) {
        return invoiceRepository.search(filter.customerId(), filter.fromDate(), filter.toDate()).stream()
                .filter(i -> filter.financialYear() == null || filter.financialYear().isBlank()
                        || filter.financialYear().trim().equalsIgnoreCase(i.getFinancialYear()))
                .filter(i -> filter.productId() == null
                        || i.getItems().stream().anyMatch(it -> it.getProduct().getId().equals(filter.productId())))
                .toList();
    }

    private Map<Long, List<CreditNote>> loadCreditNotesByInvoice(ReportFilter filter) {
        List<CreditNote> notes = creditNoteRepository.search(filter.fromDate(), filter.toDate());
        Map<Long, List<CreditNote>> byInv = new HashMap<>();
        for (CreditNote cn : notes) {
            Invoice inv = cn.getInvoice();
            if (filter.customerId() != null && !inv.getCustomer().getId().equals(filter.customerId())) {
                continue;
            }
            if (filter.financialYear() != null && !filter.financialYear().isBlank()
                    && !filter.financialYear().trim().equalsIgnoreCase(inv.getFinancialYear())) {
                continue;
            }
            if (filter.productId() != null
                    && inv.getItems().stream().noneMatch(it -> it.getProduct().getId().equals(filter.productId()))) {
                continue;
            }
            byInv.computeIfAbsent(inv.getId(), k -> new ArrayList<>()).add(cn);
        }
        return byInv;
    }

    private ReportTableDto buildSalesRegister(ReportFilter filter) {
        List<Invoice> invoices = filterInvoices(filter);
        Map<Long, List<CreditNote>> cnByInv = loadCreditNotesByInvoice(filter);
        List<List<String>> rows = new ArrayList<>();

        BigDecimal origTaxable = BigDecimal.ZERO, origCgst = BigDecimal.ZERO, origSgst = BigDecimal.ZERO, origIgst = BigDecimal.ZERO, origGross = BigDecimal.ZERO;
        BigDecimal cnTaxableTot = BigDecimal.ZERO, cnCgstTot = BigDecimal.ZERO, cnSgstTot = BigDecimal.ZERO, cnIgstTot = BigDecimal.ZERO, cnTotalTot = BigDecimal.ZERO;

        for (Invoice i : invoices) {
            List<CreditNote> cns = cnByInv.getOrDefault(i.getId(), List.of());
            BigDecimal cnTaxable = cns.stream().map(CreditNote::getTaxableAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
            BigDecimal cnCgst = cns.stream().map(CreditNote::getCgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
            BigDecimal cnSgst = cns.stream().map(CreditNote::getSgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
            BigDecimal cnIgst = cns.stream().map(CreditNote::getIgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
            BigDecimal cnAmt = cns.stream().map(CreditNote::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);

            BigDecimal netTaxable = i.getTaxableTotal().subtract(cnTaxable).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal netTotal = i.getGrandTotal().subtract(cnAmt).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            LocalDate dueDate = i.getDueDate() != null ? i.getDueDate() : com.factory.orderaudit.invoice.InvoiceService.calculateDueDate(i.getInvoiceDate(), i.getCustomer().getPaymentTerms());

            rows.add(List.of(
                    i.getInvoiceNumber(),
                    i.getInvoiceDate().toString(),
                    dueDate != null ? dueDate.toString() : "-",
                    i.getCustomerName() != null ? i.getCustomerName() : i.getCustomer().getName(),
                    i.getCustomerGstin() != null && !i.getCustomerGstin().isBlank() ? i.getCustomerGstin() : "-",
                    i.getPlaceOfSupply(),
                    i.getTaxableTotal().toString(),
                    i.getCgstTotal().toString(),
                    i.getSgstTotal().toString(),
                    i.getIgstTotal().toString(),
                    i.getGrandTotal().toString(),
                    cnAmt.toString(),
                    netTaxable.toString(),
                    netTotal.toString(),
                    i.getStatus().name()
            ));

            origTaxable = origTaxable.add(i.getTaxableTotal());
            origCgst = origCgst.add(i.getCgstTotal());
            origSgst = origSgst.add(i.getSgstTotal());
            origIgst = origIgst.add(i.getIgstTotal());
            origGross = origGross.add(i.getGrandTotal());

            cnTaxableTot = cnTaxableTot.add(cnTaxable);
            cnCgstTot = cnCgstTot.add(cnCgst);
            cnSgstTot = cnSgstTot.add(cnSgst);
            cnIgstTot = cnIgstTot.add(cnIgst);
            cnTotalTot = cnTotalTot.add(cnAmt);
        }

        BigDecimal netTaxableTot = origTaxable.subtract(cnTaxableTot).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netCgstTot = origCgst.subtract(cnCgstTot).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netSgstTot = origSgst.subtract(cnSgstTot).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netIgstTot = origIgst.subtract(cnIgstTot).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netGrandTot = origGross.subtract(cnTotalTot).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("origTaxable", origTaxable.setScale(2, RoundingMode.HALF_UP));
        totals.put("origGrandTotal", origGross.setScale(2, RoundingMode.HALF_UP));
        totals.put("creditNotes", cnTotalTot.setScale(2, RoundingMode.HALF_UP));
        totals.put("taxable", netTaxableTot);
        totals.put("cgst", netCgstTot);
        totals.put("sgst", netSgstTot);
        totals.put("igst", netIgstTot);
        totals.put("grandTotal", netGrandTot);

        return new ReportTableDto("SALES_REGISTER", "Sales Register",
                "GST Tax Invoices with customer GSTIN, credit-note adjustments, and reconciled net totals",
                List.of("Invoice No", "Date", "Due Date", "Customer", "Customer GSTIN", "Place of Supply",
                        "Orig Taxable", "CGST", "SGST", "IGST", "Gross Total", "Credit Notes", "Net Taxable", "Net Total", "Status"),
                rows, totals);
    }

    private ReportTableDto buildCustomerSales(ReportFilter filter) {
        List<Invoice> invoices = filterInvoices(filter);
        Map<Long, List<CreditNote>> cnByInv = loadCreditNotesByInvoice(filter);
        Map<String, BigDecimal[]> agg = new LinkedHashMap<>();
        Map<String, Long> counts = new LinkedHashMap<>();

        for (Invoice i : invoices) {
            String cname = i.getCustomerName() != null ? i.getCustomerName() : i.getCustomer().getName();
            String key = cname + " (" + i.getPlaceOfSupply() + ")";
            counts.merge(key, 1L, Long::sum);
            List<CreditNote> cns = cnByInv.getOrDefault(i.getId(), List.of());
            BigDecimal cnTaxable = cns.stream().map(CreditNote::getTaxableAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cnTax = cns.stream().map(c -> c.getCgstAmount().add(c.getSgstAmount()).add(c.getIgstAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cnTot = cns.stream().map(CreditNote::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal[] arr = agg.computeIfAbsent(key, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
            arr[0] = arr[0].add(i.getTaxableTotal().subtract(cnTaxable).max(BigDecimal.ZERO));
            arr[1] = arr[1].add(i.getCgstTotal().add(i.getSgstTotal()).add(i.getIgstTotal()).subtract(cnTax).max(BigDecimal.ZERO));
            arr[2] = arr[2].add(cnTot);
            arr[3] = arr[3].add(i.getGrandTotal().subtract(cnTot).max(BigDecimal.ZERO));
        }

        BigDecimal sumNet = agg.values().stream().map(a -> a[3]).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        List<List<String>> rows = agg.entrySet().stream().map(e -> List.of(
                e.getKey(),
                String.valueOf(counts.get(e.getKey())),
                e.getValue()[0].setScale(2, RoundingMode.HALF_UP).toString(),
                e.getValue()[1].setScale(2, RoundingMode.HALF_UP).toString(),
                e.getValue()[2].setScale(2, RoundingMode.HALF_UP).toString(),
                e.getValue()[3].setScale(2, RoundingMode.HALF_UP).toString()
        )).toList();

        return new ReportTableDto("CUSTOMER_SALES", "Customer-wise Sales",
                "Aggregated net sales after credit-note adjustments",
                List.of("Customer", "Invoices", "Net Taxable", "Net Tax", "Credit Notes", "Net Sales Total"),
                rows, Map.of("netSalesTotal", sumNet));
    }

    private ReportTableDto buildProductSales(ReportFilter filter) {
        List<Invoice> invoices = filterInvoices(filter);
        Map<Long, List<CreditNote>> cnByInv = loadCreditNotesByInvoice(filter);
        Map<String, BigDecimal[]> agg = new LinkedHashMap<>();

        for (Invoice i : invoices) {
            BigDecimal cnTot = cnByInv.getOrDefault(i.getId(), List.of()).stream()
                    .map(CreditNote::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal netRatio = i.getGrandTotal().compareTo(BigDecimal.ZERO) > 0
                    ? i.getGrandTotal().subtract(cnTot).max(BigDecimal.ZERO).divide(i.getGrandTotal(), 6, RoundingMode.HALF_UP)
                    : BigDecimal.ONE;

            for (InvoiceItem item : i.getItems()) {
                if (filter.productId() != null && !item.getProduct().getId().equals(filter.productId())) {
                    continue;
                }
                String key = item.getProduct().getSku() + " - " + item.getDescription();
                BigDecimal[] arr = agg.computeIfAbsent(key, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
                arr[0] = arr[0].add(item.getQuantity());
                arr[1] = arr[1].add(item.getTaxableValue().multiply(netRatio));
                arr[2] = arr[2].add(item.getLineTotal());
                arr[3] = arr[3].add(item.getLineTotal().multiply(netRatio));
            }
        }
        List<List<String>> rows = agg.entrySet().stream().map(e -> List.of(
                e.getKey(),
                fmt(e.getValue()[0]),
                e.getValue()[1].setScale(2, RoundingMode.HALF_UP).toString(),
                e.getValue()[2].setScale(2, RoundingMode.HALF_UP).toString(),
                e.getValue()[3].setScale(2, RoundingMode.HALF_UP).toString()
        )).toList();
        BigDecimal netTotal = agg.values().stream().map(a -> a[3]).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        return new ReportTableDto("PRODUCT_SALES", "Product-wise Sales",
                "Aggregated by SKU (gross & credit-note adjusted net totals)",
                List.of("Product", "Qty Sold", "Net Taxable", "Gross Incl. GST", "Net Incl. GST"),
                rows, Map.of("netSalesTotal", netTotal));
    }

    private ReportTableDto buildGstSummary(ReportFilter filter) {
        List<Invoice> invoices = filterInvoices(filter);
        Map<Long, List<CreditNote>> cnByInv = loadCreditNotesByInvoice(filter);
        // indices: 0=count, 1=origTaxable, 2=origCgst, 3=origSgst, 4=origIgst, 5=origTotal,
        //          6=cnTaxable, 7=cnCgst, 8=cnSgst, 9=cnIgst, 10=cnTotal
        Map<String, BigDecimal[]> buckets = new LinkedHashMap<>();

        for (Invoice i : invoices) {
            String supplyType = i.isInterState() ? "Inter-State (GSTR-1 B2B/B2CL IGST)" : "Intra-State (GSTR-1 CGST+SGST)";
            String regType = (i.getCustomerGstin() != null && !i.getCustomerGstin().isBlank()) ? "Registered (B2B)" : "Unregistered (B2C)";
            String key = supplyType + " | " + regType;
            BigDecimal[] arr = buckets.computeIfAbsent(key, k -> {
                BigDecimal[] a = new BigDecimal[11];
                Arrays.fill(a, BigDecimal.ZERO);
                return a;
            });
            arr[0] = arr[0].add(BigDecimal.ONE);
            arr[1] = arr[1].add(i.getTaxableTotal());
            arr[2] = arr[2].add(i.getCgstTotal());
            arr[3] = arr[3].add(i.getSgstTotal());
            arr[4] = arr[4].add(i.getIgstTotal());
            arr[5] = arr[5].add(i.getGrandTotal());

            for (CreditNote cn : cnByInv.getOrDefault(i.getId(), List.of())) {
                arr[6] = arr[6].add(cn.getTaxableAmount());
                arr[7] = arr[7].add(cn.getCgstAmount());
                arr[8] = arr[8].add(cn.getSgstAmount());
                arr[9] = arr[9].add(cn.getIgstAmount());
                arr[10] = arr[10].add(cn.getAmount());
            }
        }

        // Handle credit notes whose original invoice fell outside the date filter window cleanly
        Set<Long> seenInvIds = new HashSet<>();
        invoices.forEach(i -> seenInvIds.add(i.getId()));
        for (Map.Entry<Long, List<CreditNote>> entry : cnByInv.entrySet()) {
            if (seenInvIds.contains(entry.getKey())) continue;
            for (CreditNote cn : entry.getValue()) {
                Invoice i = cn.getInvoice();
                String supplyType = i.isInterState() ? "Inter-State (GSTR-1 B2B/B2CL IGST)" : "Intra-State (GSTR-1 CGST+SGST)";
                String regType = (i.getCustomerGstin() != null && !i.getCustomerGstin().isBlank()) ? "Registered (B2B)" : "Unregistered (B2C)";
                String key = supplyType + " | " + regType;
                BigDecimal[] arr = buckets.computeIfAbsent(key, k -> {
                    BigDecimal[] a = new BigDecimal[11];
                    Arrays.fill(a, BigDecimal.ZERO);
                    return a;
                });
                arr[6] = arr[6].add(cn.getTaxableAmount());
                arr[7] = arr[7].add(cn.getCgstAmount());
                arr[8] = arr[8].add(cn.getSgstAmount());
                arr[9] = arr[9].add(cn.getIgstAmount());
                arr[10] = arr[10].add(cn.getAmount());
            }
        }

        BigDecimal origTaxable = BigDecimal.ZERO, origCgst = BigDecimal.ZERO, origSgst = BigDecimal.ZERO, origIgst = BigDecimal.ZERO, origTotal = BigDecimal.ZERO;
        BigDecimal cnTaxable = BigDecimal.ZERO, cnCgst = BigDecimal.ZERO, cnSgst = BigDecimal.ZERO, cnIgst = BigDecimal.ZERO, cnTotal = BigDecimal.ZERO;

        List<List<String>> rows = new ArrayList<>();
        for (Map.Entry<String, BigDecimal[]> e : buckets.entrySet()) {
            BigDecimal[] a = e.getValue();
            BigDecimal netTaxable = a[1].subtract(a[6]).setScale(2, RoundingMode.HALF_UP);
            BigDecimal netCgst = a[2].subtract(a[7]).setScale(2, RoundingMode.HALF_UP);
            BigDecimal netSgst = a[3].subtract(a[8]).setScale(2, RoundingMode.HALF_UP);
            BigDecimal netIgst = a[4].subtract(a[9]).setScale(2, RoundingMode.HALF_UP);
            BigDecimal netTotal = a[5].subtract(a[10]).setScale(2, RoundingMode.HALF_UP);

            rows.add(List.of(
                    e.getKey(),
                    String.valueOf(a[0].intValue()),
                    a[1].setScale(2, RoundingMode.HALF_UP).toString(),
                    a[2].setScale(2, RoundingMode.HALF_UP).toString(),
                    a[3].setScale(2, RoundingMode.HALF_UP).toString(),
                    a[4].setScale(2, RoundingMode.HALF_UP).toString(),
                    a[5].setScale(2, RoundingMode.HALF_UP).toString(),
                    a[10].setScale(2, RoundingMode.HALF_UP).toString(),
                    netTaxable.toString(),
                    netCgst.toString(),
                    netSgst.toString(),
                    netIgst.toString(),
                    netTotal.toString()
            ));

            origTaxable = origTaxable.add(a[1]);
            origCgst = origCgst.add(a[2]);
            origSgst = origSgst.add(a[3]);
            origIgst = origIgst.add(a[4]);
            origTotal = origTotal.add(a[5]);
            cnTaxable = cnTaxable.add(a[6]);
            cnCgst = cnCgst.add(a[7]);
            cnSgst = cnSgst.add(a[8]);
            cnIgst = cnIgst.add(a[9]);
            cnTotal = cnTotal.add(a[10]);
        }

        BigDecimal netTaxableTot = origTaxable.subtract(cnTaxable).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netCgstTot = origCgst.subtract(cnCgst).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netSgstTot = origSgst.subtract(cnSgst).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netIgstTot = origIgst.subtract(cnIgst).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netTotalTot = origTotal.subtract(cnTotal).setScale(2, RoundingMode.HALF_UP);

        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("origTaxable", origTaxable.setScale(2, RoundingMode.HALF_UP));
        totals.put("origCgst", origCgst.setScale(2, RoundingMode.HALF_UP));
        totals.put("origSgst", origSgst.setScale(2, RoundingMode.HALF_UP));
        totals.put("origIgst", origIgst.setScale(2, RoundingMode.HALF_UP));
        totals.put("origTotal", origTotal.setScale(2, RoundingMode.HALF_UP));
        totals.put("creditNoteTaxable", cnTaxable.setScale(2, RoundingMode.HALF_UP));
        totals.put("creditNoteCgst", cnCgst.setScale(2, RoundingMode.HALF_UP));
        totals.put("creditNoteSgst", cnSgst.setScale(2, RoundingMode.HALF_UP));
        totals.put("creditNoteIgst", cnIgst.setScale(2, RoundingMode.HALF_UP));
        totals.put("creditNoteTotal", cnTotal.setScale(2, RoundingMode.HALF_UP));
        totals.put("netTaxable", netTaxableTot);
        totals.put("netCgst", netCgstTot);
        totals.put("netSgst", netSgstTot);
        totals.put("netIgst", netIgstTot);
        totals.put("netTaxTotal", netCgstTot.add(netSgstTot).add(netIgstTot).setScale(2, RoundingMode.HALF_UP));
        totals.put("netTotal", netTotalTot);

        return new ReportTableDto("GST_SUMMARY", "GST Outward Supplies Summary (GSTR-1 / GSTR-3B Mapping)",
                "Internal audit summary reconciling original outward invoices, GST credit-note adjustments, and net liability (not an official GSTN filing)",
                List.of("Supply Category", "Invoices", "Orig Taxable", "Orig CGST", "Orig SGST", "Orig IGST", "Orig Total",
                        "CN Adjustments", "Net Taxable", "Net CGST", "Net SGST", "Net IGST", "Net Total"),
                rows, totals);
    }

    private ReportTableDto buildPurchaseRegister(ReportFilter filter) {
        List<Purchase> purchases = purchaseRepository.search(filter.fromDate(), filter.toDate()).stream()
                .filter(p -> filter.supplierId() == null || p.getSupplier().getId().equals(filter.supplierId()))
                .filter(p -> filter.productId() == null || p.getItems().stream()
                        .anyMatch(pi -> pi.getInventoryItem().getProduct() != null
                                && pi.getInventoryItem().getProduct().getId().equals(filter.productId())))
                .toList();
        List<List<String>> rows = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal receivedTotal = BigDecimal.ZERO;
        for (Purchase p : purchases) {
            String itemsDesc = p.getItems().stream()
                    .map(pi -> pi.getInventoryItem().getName() + " (" + fmt(pi.getQuantity()) + " " + pi.getUnitCode() + " @ " + fmt(pi.getUnitRate()) + ")")
                    .reduce((a, b) -> a + "; " + b).orElse("-");
            rows.add(List.of(p.getPurchaseNumber(), p.getPurchaseDate().toString(), p.getSupplier().getName(),
                    itemsDesc, p.getSubtotal().toString(), p.getTaxAmount().toString(), p.getTotalAmount().toString(), p.getStatus().name()));
            total = total.add(p.getTotalAmount());
            if (p.getStatus() == PurchaseStatus.RECEIVED) {
                receivedTotal = receivedTotal.add(p.getTotalAmount());
            }
        }
        return new ReportTableDto("PURCHASE_REGISTER", "Purchase Register", "Raw & packaging material purchases",
                List.of("PO Number", "Date", "Supplier", "Items", "Subtotal", "Tax", "Total", "Status"),
                rows, Map.of("totalPurchases", total.setScale(2, RoundingMode.HALF_UP),
                        "receivedPurchases", receivedTotal.setScale(2, RoundingMode.HALF_UP)));
    }

    private ReportTableDto buildStockSummary(String key, String title, InventoryItemType type, ReportFilter filter) {
        List<StockBalance> balances = stockBalanceRepository.searchSummary(type, null).stream()
                .filter(sb -> filter.productId() == null
                        || (sb.getInventoryItem().getProduct() != null
                        && sb.getInventoryItem().getProduct().getId().equals(filter.productId())))
                .toList();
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
        BigDecimal totalVal = balances.stream().map(StockBalance::getTotalValue).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        return new ReportTableDto(key, title,
                "Live Closing Stock Balances as of " + LocalDate.now()
                        + " (current balance snapshot; use Stock Ledger for historical date movements)",
                List.of("Code", "Item", "Unit", "Closing Qty", "Avg Cost", "Total Value", "Reorder Level", "Status"),
                rows, Map.of("totalValue", totalVal, "snapshotType", "CLOSING_BALANCE_LIVE", "asOfDate", LocalDate.now().toString()));
    }

    private ReportTableDto buildStockLedger(ReportFilter filter) {
        List<StockLedger> entries = stockLedgerRepository.findAllForReport(null, filter.fromDate(), filter.toDate()).stream()
                .filter(sl -> filter.productId() == null
                        || (sl.getInventoryItem().getProduct() != null
                        && sl.getInventoryItem().getProduct().getId().equals(filter.productId())))
                .toList();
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
        BigDecimal totalLedgerCost = entries.stream().map(StockLedger::getTotalCost).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        return new ReportTableDto("STOCK_LEDGER", "Stock Ledger", "Immutable source-linked inventory movements",
                List.of("Date", "Item", "Transaction Type", "Qty Delta", "Balance After", "Unit", "Unit Cost", "Total Cost", "Source Document"),
                rows, Map.of("movements", entries.size(), "totalMovementValue", totalLedgerCost));
    }

    private ReportTableDto buildProductionReport(ReportFilter filter) {
        List<ProductionRun> runs = productionRunRepository.search(filter.fromDate(), filter.toDate()).stream()
                .filter(r -> filter.productId() == null || r.getProduct().getId().equals(filter.productId()))
                .map(r -> productionRunRepository.findDetailedById(r.getId()).orElse(r))
                .toList();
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

    private ReportTableDto buildConsumptionVariance(ReportFilter filter) {
        List<ProductionRun> runs = productionRunRepository.search(filter.fromDate(), filter.toDate()).stream()
                .filter(r -> filter.productId() == null || r.getProduct().getId().equals(filter.productId()))
                .map(r -> productionRunRepository.findDetailedById(r.getId()).orElse(r))
                .toList();
        List<List<String>> rows = new ArrayList<>();
        for (ProductionRun r : runs) {
            for (MaterialIssue mi : r.getMaterialIssues()) {
                BigDecimal actualUsed = mi.getActualConsumedQty() != null && mi.getActualConsumedQty().compareTo(BigDecimal.ZERO) > 0
                        ? mi.getActualConsumedQty()
                        : mi.getIssuedQty();
                rows.add(List.of(
                        r.getRunNumber(), r.getProductionDate().toString(), r.getProduct().getName(),
                        mi.getInventoryItem().getName(), mi.getItemRole().name(), mi.getUnitCode(),
                        fmt(mi.getPlannedQty()), fmt(actualUsed), fmt(mi.getVarianceQty()),
                        mi.getVariancePct() + "%", mi.isVarianceFlagged() ? "FLAGGED" : "OK"
                ));
            }
        }
        return new ReportTableDto("CONSUMPTION_VARIANCE", "Planned vs Actual Consumption", "BOM variance against 3% tolerance",
                List.of("Run No", "Date", "Product", "Material", "Role", "Unit", "Planned", "Actual", "Diff", "Var %", "Alert"),
                rows, Map.of("lines", rows.size()));
    }

    private ReportTableDto buildYieldWastage(ReportFilter filter) {
        List<ProductionRun> runs = productionRunRepository.search(filter.fromDate(), filter.toDate()).stream()
                .filter(r -> filter.productId() == null || r.getProduct().getId().equals(filter.productId()))
                .map(r -> productionRunRepository.findDetailedById(r.getId()).orElse(r))
                .toList();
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
                rows, Map.of("runs", runs.size()));
    }

    private ReportTableDto buildCostPerPacket(ReportFilter filter) {
        List<CostingRecord> list = costingRecordRepository.findAllDetailed(filter.fromDate(), filter.toDate()).stream()
                .filter(cr -> filter.productId() == null || cr.getProductionRun().getProduct().getId().equals(filter.productId()))
                .toList();
        List<List<String>> rows = list.stream().map(cr -> List.of(
                cr.getProductionRun().getRunNumber(),
                cr.getProductionRun().getProductionDate().toString(),
                cr.getProductionRun().getProduct().getName(),
                cr.getStatus().name(),
                cr.getRawMaterialCost().toString(),
                cr.getPackagingCost().toString(),
                cr.getLabourCost().toString(),
                cr.getGasPowerCost().toString(),
                cr.getPlannedProductionCost().toString(),
                cr.getTotalProductionCost().toString(),
                cr.getCostVarianceAmount().toString() + " (" + cr.getCostVariancePct() + "%)",
                fmt(cr.getGoodOutputQty()),
                cr.getCostPerPacket().setScale(4, RoundingMode.HALF_UP).toString(),
                cr.getSellingPricePerPacket().toString(),
                cr.getEstimatedMarginPerPacket().setScale(2, RoundingMode.HALF_UP).toString() + " (" + cr.getEstimatedMarginPct() + "%)"
        )).toList();
        BigDecimal totalActualCost = list.stream().map(CostingRecord::getTotalProductionCost).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalPlannedCost = list.stream().map(CostingRecord::getPlannedProductionCost).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        return new ReportTableDto("COST_PER_PACKET", "Cost per Packet, Variance & Finalization",
                "Carrying-value material valuation + run overheads vs planned BOM cost",
                List.of("Run No", "Date", "Product", "Status", "Raw Mat", "Packaging", "Labour", "Gas/Power",
                        "Planned Cost", "Actual Cost", "Cost Variance", "Good Pkts", "Cost/Pkt", "Selling Price (Ex-Tax)", "Est. Margin"),
                rows, Map.of("totalActualCost", totalActualCost, "totalPlannedCost", totalPlannedCost));
    }

    private ReportTableDto buildPaymentsCollections(ReportFilter filter) {
        List<Payment> payments = paymentRepository.search(filter.customerId(), filter.fromDate(), filter.toDate());
        List<List<String>> rows = payments.stream().map(p -> {
            BigDecimal activeAlloc = p.getStatus() == PaymentStatus.RECORDED
                    ? p.getAllocations().stream().filter(a -> !a.isReversed())
                            .map(a -> a.getAllocatedAmount()).reduce(BigDecimal.ZERO, BigDecimal::add)
                    : BigDecimal.ZERO;
            BigDecimal unalloc = p.getStatus() == PaymentStatus.RECORDED
                    ? p.getAmount().subtract(activeAlloc).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            String allocDesc = p.getAllocations().stream()
                    .map(a -> a.getInvoice().getInvoiceNumber() + ": " + a.getAllocatedAmount() + (a.isReversed() ? " [REV]" : ""))
                    .reduce((a, b) -> a + "; " + b)
                    .orElse("Unallocated");
            return List.of(
                    p.getPaymentNumber(),
                    p.getPaymentDate().toString(),
                    p.getCustomer().getName(),
                    p.getPaymentMode(),
                    p.getReferenceNumber() != null ? p.getReferenceNumber() : "-",
                    p.getStatus().name(),
                    p.getAmount().toString(),
                    unalloc.toString(),
                    allocDesc,
                    p.getReversalReason() != null ? p.getReversalReason() : "-"
            );
        }).toList();

        BigDecimal totalCollected = payments.stream()
                .filter(p -> p.getStatus() == PaymentStatus.RECORDED)
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalReversed = payments.stream()
                .filter(p -> p.getStatus() == PaymentStatus.REVERSED)
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        return new ReportTableDto("PAYMENTS_COLLECTIONS", "Payments & Collections",
                "Customer receipts, invoice allocations, unallocated advances, and reversal history",
                List.of("Payment No", "Date", "Customer", "Mode", "Reference", "Status", "Amount", "Unallocated", "Allocated Invoices", "Reversal Reason"),
                rows, Map.of("totalCollected", totalCollected, "totalReversed", totalReversed));
    }

    private ReportTableDto buildOutstandingReceivables(ReportFilter filter, boolean ageing) {
        LocalDate asOfDate = filter.toDate();
        List<CustomerReceivableDto> list = paymentService.getReceivablesAgeing(asOfDate).stream()
                .filter(r -> filter.customerId() == null || r.customerId().equals(filter.customerId()))
                .toList();
        List<List<String>> rows = list.stream().map(r -> ageing
                ? List.of(
                        r.customerName(), r.customerType(), r.totalInvoiced().toString(), r.totalReceipts().toString(),
                        r.unallocatedAdvance().toString(), r.totalCreditNotes().toString(), r.outstandingBalance().toString(),
                        r.netReceivable().toString(), r.currentNotDue().toString(), r.days1To30().toString(),
                        r.days31To60().toString(), r.days61To90().toString(), r.days90Plus().toString())
                : List.of(
                        r.customerName(), r.customerType(), r.totalInvoiced().toString(), r.totalPaid().toString(),
                        r.unallocatedAdvance().toString(), r.totalCreditNotes().toString(),
                        r.outstandingBalance().toString(), r.netReceivable().toString())
        ).toList();

        BigDecimal totalDue = list.stream().map(CustomerReceivableDto::outstandingBalance).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalUnalloc = list.stream().map(CustomerReceivableDto::unallocatedAdvance).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalNet = list.stream().map(CustomerReceivableDto::netReceivable).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalOverdue = list.stream().map(CustomerReceivableDto::overdueBalance).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);

        if (ageing) {
            return new ReportTableDto("RECEIVABLES_AGEING", "Receivables Ageing (Due-Date Based)",
                    "Customer dues as of " + (asOfDate != null ? asOfDate : LocalDate.now())
                            + " using invoice due dates, active payments, reversals, credit notes & unallocated advances",
                    List.of("Customer", "Type", "Invoiced", "Receipts", "Unalloc Adv", "Credit Notes",
                            "Outstanding", "Net Receivable", "Current (Not Due)", "1-30 Overdue", "31-60 Overdue", "61-90 Overdue", "90+ Overdue"),
                    rows, Map.of("totalOutstanding", totalDue, "totalUnallocatedAdvance", totalUnalloc,
                            "netReceivable", totalNet, "totalOverdue", totalOverdue));
        }
        return new ReportTableDto("OUTSTANDING_RECEIVABLES", "Outstanding Receivables",
                "Customer-wise receivable balances & unallocated advances",
                List.of("Customer", "Type", "Invoiced", "Allocated Paid", "Unallocated Adv", "Credit Notes", "Outstanding Balance", "Net Receivable"),
                rows, Map.of("totalOutstanding", totalDue, "totalUnallocatedAdvance", totalUnalloc, "netReceivable", totalNet));
    }

    private String fmt(BigDecimal val) {
        if (val == null) return "0";
        return val.stripTrailingZeros().toPlainString();
    }
}

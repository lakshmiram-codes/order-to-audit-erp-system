package com.factory.orderaudit.reports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public class ReportDtos {

    public record ReportFilter(
            LocalDate fromDate,
            LocalDate toDate,
            Long customerId,
            Long supplierId,
            Long productId,
            String month,
            String financialYear
    ) {}

    public record ReportTableDto(
            String reportKey,
            String title,
            String subtitle,
            List<String> columns,
            List<List<String>> rows,
            Map<String, Object> totals
    ) {}

    public record VarianceAlertDto(
            Long productionRunId,
            String runNumber,
            String productName,
            LocalDate productionDate,
            String alertType, // YIELD or CONSUMPTION
            String itemName,
            BigDecimal variancePct,
            String details
    ) {}

    public record RecentActivityDto(
            String type,
            String referenceNumber,
            LocalDate date,
            String partyOrProduct,
            BigDecimal amountOrQty,
            String status
    ) {}

    public record DashboardSummaryDto(
            long todaysOrders,
            long pendingOrders,
            BigDecimal totalSales,
            BigDecimal monthlySales,
            BigDecimal totalPurchases,
            BigDecimal monthlyPurchases,
            BigDecimal totalCollections,
            BigDecimal monthlyCollections,
            BigDecimal grossMargin,
            BigDecimal grossMarginPct,
            BigDecimal rawMaterialStockValue,
            BigDecimal finishedGoodsPackets,
            long lowStockAlertCount,
            long totalProductionRuns,
            long yieldVarianceAlertCount,
            long consumptionVarianceAlertCount,
            long finalizedCostingCount,
            long provisionalCostingCount,
            BigDecimal avgCostVariancePct,
            BigDecimal latestCostPerPacket,
            BigDecimal outstandingReceivables,
            BigDecimal overdueReceivables,
            BigDecimal unallocatedAdvances,
            List<VarianceAlertDto> varianceAlerts,
            List<RecentActivityDto> recentTransactions,
            List<Map<String, Object>> salesTrend,
            List<Map<String, Object>> monthlySalesTrend,
            List<Map<String, Object>> monthlyCollectionTrend,
            List<Map<String, Object>> salesVsPurchases,
            List<Map<String, Object>> productWiseSales,
            List<Map<String, Object>> receivablesAgeing,
            List<Map<String, Object>> plannedVsActualProduction,
            List<Map<String, Object>> productionCostBreakdown,
            List<Map<String, Object>> stockComposition
    ) {}

    public record SalesmanSummaryDto(
            long totalOrders,
            long pendingOrders,
            long dispatchedOrders,
            BigDecimal totalOrderValue,
            List<Map<String, Object>> customerWiseSales
    ) {}
}

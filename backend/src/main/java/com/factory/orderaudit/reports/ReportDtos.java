package com.factory.orderaudit.reports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public class ReportDtos {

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
            BigDecimal totalPurchases,
            BigDecimal rawMaterialStockValue,
            BigDecimal finishedGoodsPackets,
            long totalProductionRuns,
            long yieldVarianceAlertCount,
            long consumptionVarianceAlertCount,
            BigDecimal latestCostPerPacket,
            BigDecimal outstandingReceivables,
            List<VarianceAlertDto> varianceAlerts,
            List<RecentActivityDto> recentTransactions,
            List<Map<String, Object>> salesTrend,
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

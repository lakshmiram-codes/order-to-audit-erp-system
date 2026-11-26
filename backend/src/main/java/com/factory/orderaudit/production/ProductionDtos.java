package com.factory.orderaudit.production;

import com.factory.orderaudit.bom.PackagingRule;
import com.factory.orderaudit.costing.CostingService;
import com.factory.orderaudit.inventory.InventoryItemType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public class ProductionDtos {

    public record CreateProductionRunRequest(
            @NotNull Long productId,
            Long bomId,
            Long packSizeId,
            @NotNull @DecimalMin("0.01") BigDecimal batchSize,
            LocalDate productionDate,
            String notes
    ) {}

    public record MaterialIssueItemRequest(
            @NotNull Long inventoryItemId,
            @NotNull @DecimalMin("0.0001") BigDecimal issuedQty,
            String unitCode,
            @DecimalMin("0.0000") BigDecimal wastageQty
    ) {}

    public record IssueMaterialsRequest(
            @NotEmpty @Valid List<MaterialIssueItemRequest> items
    ) {}

    public record PackagingUsageRequest(
            @NotNull Long inventoryItemId,
            @NotNull @DecimalMin("0.0000") BigDecimal usedQty,
            @DecimalMin("0.0000") BigDecimal damagedQty,
            String unitCode
    ) {}

    public record RecordOutputRequest(
            @NotNull @DecimalMin("0.0001") BigDecimal goodOutputQty,
            @DecimalMin("0.0000") BigDecimal damagedOutputQty,
            @DecimalMin("0.0000") BigDecimal rawMaterialWastageQty,
            @DecimalMin("0.0000") BigDecimal damagedPouchesQty,
            @DecimalMin("0.0000") BigDecimal cartonsUsed,
            Long pouchInventoryItemId,
            Long cartonInventoryItemId,
            @Valid List<PackagingUsageRequest> packagingUsages,
            String remarks
    ) {}

    public record AddExpenseRequest(
            @NotBlank String expenseType, // LABOUR, GAS_POWER, OTHER
            @NotBlank String description,
            @NotNull @DecimalMin("0.01") BigDecimal amount
    ) {}

    public record MaterialIssueDto(
            Long id,
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemRole,
            PackagingRule packagingRule,
            BigDecimal plannedQty,
            BigDecimal issuedQty,
            BigDecimal wastageQty,
            String unitCode,
            BigDecimal availableStock,
            BigDecimal varianceQty,
            BigDecimal variancePct,
            boolean varianceFlagged,
            BigDecimal unitCost,
            BigDecimal totalCost,
            boolean confirmed
    ) {}

    public record ProductionExpenseDto(
            Long id,
            String expenseType,
            String description,
            BigDecimal amount,
            OffsetDateTime recordedAt
    ) {
        public static ProductionExpenseDto from(ProductionExpense e) {
            return new ProductionExpenseDto(e.getId(), e.getExpenseType(), e.getDescription(), e.getAmount(), e.getRecordedAt());
        }
    }

    public record ProductionRunDto(
            Long id,
            String runNumber,
            Long productId,
            String productName,
            Long packSizeId,
            String packLabel,
            Long bomId,
            int bomVersion,
            BigDecimal batchSize,
            LocalDate productionDate,
            BigDecimal expectedOutputQty,
            BigDecimal actualGoodOutput,
            BigDecimal damagedOutputQty,
            BigDecimal rawMaterialWastageQty,
            BigDecimal damagedPackagingQty,
            BigDecimal cartonsUsed,
            BigDecimal yieldVariancePct,
            boolean yieldAlert,
            boolean consumptionAlert,
            ProductionRunStatus status,
            String supervisorName,
            OffsetDateTime postedAt,
            String notes,
            List<MaterialIssueDto> materialIssues,
            List<ProductionExpenseDto> expenses,
            CostingService.CostingDto costing
    ) {}
}

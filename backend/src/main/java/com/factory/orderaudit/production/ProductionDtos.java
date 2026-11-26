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
            @NotNull(message = "Finished product is required") Long productId,
            Long bomId,
            Long packSizeId,
            @DecimalMin(value = "0.0001", message = "Batch size must be positive") BigDecimal batchSize,
            @DecimalMin(value = "0.0001", message = "Planned output quantity must be positive") BigDecimal plannedOutputQty,
            LocalDate productionDate,
            OffsetDateTime plannedStartAt,
            Long supervisorId,
            ProductionRunStatus initialStatus,
            String notes
    ) {
        public CreateProductionRunRequest(
                Long productId,
                Long bomId,
                Long packSizeId,
                BigDecimal batchSize,
                LocalDate productionDate,
                String notes
        ) {
            this(productId, bomId, packSizeId, batchSize, null, productionDate, null, null, null, notes);
        }
    }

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

    public record MaterialActualItemRequest(
            @NotNull(message = "Inventory item is required") Long inventoryItemId,
            @NotNull(message = "Actual consumed quantity is required")
            @DecimalMin(value = "0.0000", message = "Actual consumed quantity cannot be negative") BigDecimal actualConsumedQty,
            @DecimalMin(value = "0.0000", message = "Wastage/damaged quantity cannot be negative") BigDecimal wastageQty,
            @DecimalMin(value = "0.0000", message = "Returned quantity cannot be negative") BigDecimal returnedQty,
            String unitCode,
            String remarks
    ) {}

    public record RecordActualMaterialsRequest(
            @NotEmpty(message = "Material actuals list cannot be empty") @Valid List<MaterialActualItemRequest> items
    ) {}

    public record RecordProductionOutputRequest(
            @NotNull(message = "Good output quantity is required")
            @DecimalMin(value = "0.0000", message = "Good output quantity cannot be negative") BigDecimal goodOutputQty,
            @DecimalMin(value = "0.0000", message = "Rejected output quantity cannot be negative") BigDecimal rejectedOutputQty,
            String unitCode,
            String notes,
            String remarks,
            boolean allowYieldOverrun
    ) {}

    public record CompleteProductionRequest(
            String completionNotes
    ) {}

    public record CancelProductionRequest(
            String reason
    ) {}

    public record AddExpenseRequest(
            @NotBlank String expenseType,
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
            BigDecimal plannedBaseQty,
            String baseUnitCode,
            BigDecimal issuedQty,
            BigDecimal actualConsumedQty,
            BigDecimal wastageQty,
            BigDecimal returnedQty,
            BigDecimal actualBaseQty,
            String unitCode,
            BigDecimal availableStock,
            BigDecimal varianceQty,
            BigDecimal variancePct,
            boolean varianceFlagged,
            BigDecimal unitCost,
            BigDecimal totalCost,
            boolean confirmed,
            String remarks
    ) {}

    public record ProductionOutputSnapshotDto(
            Long id,
            Long productId,
            Long packSizeId,
            String unitCode,
            BigDecimal goodOutputQty,
            BigDecimal rejectedOutputQty,
            OffsetDateTime recordedAt,
            String recordedByUsername,
            String remarks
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

    public record MaterialAvailabilityDto(
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemRole,
            BigDecimal requiredQty,
            String unitCode,
            BigDecimal requiredBaseQty,
            String baseUnitCode,
            BigDecimal availableBaseQty,
            BigDecimal shortageBaseQty,
            BigDecimal availableQty,
            BigDecimal shortageQty,
            boolean sufficient
    ) {}

    public record ProductionAvailabilityDto(
            Long productionRunId,
            String runNumber,
            BigDecimal plannedOutputQty,
            String outputUnitCode,
            boolean allSufficient,
            List<MaterialAvailabilityDto> materials
    ) {}

    public record MaterialVarianceDto(
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemRole,
            BigDecimal plannedQty,
            BigDecimal issuedQty,
            BigDecimal actualConsumedQty,
            BigDecimal damagedQty,
            BigDecimal returnedQty,
            String unitCode,
            BigDecimal varianceQty,
            BigDecimal variancePct,
            VarianceStatus varianceStatus,
            String remarks
    ) {}

    public record ProductionVarianceDto(
            Long productionRunId,
            String runNumber,
            String productName,
            String packLabel,
            ProductionRunStatus status,
            BigDecimal tolerancePct,
            BigDecimal expectedOutputQty,
            BigDecimal actualGoodOutput,
            BigDecimal rejectedOutputQty,
            String outputUnitCode,
            BigDecimal outputShortfallQty,
            BigDecimal yieldVariancePct,
            VarianceStatus yieldStatus,
            boolean yieldAlert,
            boolean consumptionAlert,
            List<MaterialVarianceDto> materials
    ) {}

    public record ProductionRunDto(
            Long id,
            String runNumber,
            Long productId,
            String productName,
            Long packSizeId,
            String packLabel,
            Long bomId,
            String bomCode,
            int bomVersion,
            BigDecimal batchSize,
            LocalDate productionDate,
            OffsetDateTime plannedStartAt,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            BigDecimal expectedOutputQty,
            String expectedOutputUnitCode,
            BigDecimal actualGoodOutput,
            BigDecimal damagedOutputQty,
            BigDecimal rawMaterialWastageQty,
            BigDecimal damagedPackagingQty,
            BigDecimal cartonsUsed,
            BigDecimal yieldVariancePct,
            boolean yieldAlert,
            boolean consumptionAlert,
            boolean actualsRecorded,
            ProductionRunStatus status,
            Long supervisorId,
            String supervisorName,
            OffsetDateTime postedAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            String notes,
            List<MaterialIssueDto> materialIssues,
            List<ProductionOutputSnapshotDto> outputs,
            List<ProductionExpenseDto> expenses,
            CostingService.CostingDto costing
    ) {}
}

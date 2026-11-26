package com.factory.orderaudit.production;

public enum ProductionRunStatus {
    CREATED,
    DRAFT,
    PLANNED,
    IN_PROGRESS,
    MATERIALS_ISSUED,
    COMPLETED,
    POSTED,
    CANCELLED;

    public boolean isFinalized() {
        return this == COMPLETED || this == POSTED;
    }

    public boolean isEditableDraft() {
        return this == DRAFT || this == PLANNED || this == CREATED;
    }
}

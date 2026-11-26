package com.factory.orderaudit.supplier;

import jakarta.validation.constraints.NotBlank;

public final class SupplierDtos {

    private SupplierDtos() {
    }

    public record SupplierDto(
            Long id,
            String code,
            String name,
            String gstin,
            String contactPerson,
            String state,
            String stateCode,
            String pincode,
            String phone,
            String email,
            String address,
            String paymentTerms,
            String supplierCategory,
            boolean active
    ) {
        public static SupplierDto from(Supplier s) {
            return new SupplierDto(
                    s.getId(),
                    s.getCode(),
                    s.getName(),
                    s.getGstin(),
                    s.getContactPerson(),
                    s.getState(),
                    s.getStateCode(),
                    s.getPincode(),
                    s.getPhone(),
                    s.getEmail(),
                    s.getAddress(),
                    s.getPaymentTerms(),
                    s.getSupplierCategory(),
                    s.isActive()
            );
        }
    }

    public record CreateSupplierRequest(
            @NotBlank(message = "Supplier code is required") String code,
            @NotBlank(message = "Supplier name is required") String name,
            String gstin,
            String contactPerson,
            @NotBlank(message = "State is required") String state,
            @NotBlank(message = "State code is required") String stateCode,
            String pincode,
            String phone,
            String email,
            String address,
            String paymentTerms,
            String supplierCategory
    ) {
        public CreateSupplierRequest(
                String code,
                String name,
                String gstin,
                String state,
                String stateCode,
                String phone,
                String email,
                String address
        ) {
            this(code, name, gstin, null, state, stateCode, null, phone, email, address, "Net 30", "RAW_MATERIAL");
        }
    }
}

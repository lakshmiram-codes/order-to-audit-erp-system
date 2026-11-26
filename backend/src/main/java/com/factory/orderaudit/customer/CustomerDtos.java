package com.factory.orderaudit.customer;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public class CustomerDtos {

    public record CustomerDto(
            Long id,
            String code,
            String name,
            CustomerType customerType,
            String gstin,
            String state,
            String stateCode,
            String phone,
            String email,
            BigDecimal creditLimit,
            Long assignedSalesmanId,
            String assignedSalesmanName,
            boolean active
    ) {
        public static CustomerDto from(Customer c) {
            return new CustomerDto(
                    c.getId(),
                    c.getCode(),
                    c.getName(),
                    c.getCustomerType(),
                    c.getGstin(),
                    c.getState(),
                    c.getStateCode(),
                    c.getPhone(),
                    c.getEmail(),
                    c.getCreditLimit(),
                    c.getAssignedSalesman() != null ? c.getAssignedSalesman().getId() : null,
                    c.getAssignedSalesman() != null ? c.getAssignedSalesman().getFullName() : null,
                    c.isActive()
            );
        }
    }

    public record CreateCustomerRequest(
            @NotBlank String code,
            @NotBlank String name,
            @NotNull CustomerType customerType,
            String gstin,
            @NotBlank String state,
            @NotBlank String stateCode,
            String phone,
            String email,
            @DecimalMin("0.00") BigDecimal creditLimit,
            Long assignedSalesmanId,
            String addressLine1,
            String city,
            String pincode
    ) {}

    public record CustomerPriceRequest(
            @NotNull Long productId,
            @NotNull @DecimalMin("0.01") BigDecimal customPrice,
            @NotNull LocalDate effectiveFrom,
            LocalDate effectiveTo
    ) {}
}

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
            String pan,
            String contactPerson,
            String billingAddress,
            String shippingAddress,
            String city,
            String state,
            String stateCode,
            String pincode,
            String country,
            String phone,
            String email,
            String paymentTerms,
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
                    c.getPan(),
                    c.getContactPerson(),
                    c.getBillingAddress(),
                    c.getShippingAddress(),
                    c.getCity(),
                    c.getState(),
                    c.getStateCode(),
                    c.getPincode(),
                    c.getCountry(),
                    c.getPhone(),
                    c.getEmail(),
                    c.getPaymentTerms(),
                    c.getCreditLimit(),
                    c.getAssignedSalesman() != null ? c.getAssignedSalesman().getId() : null,
                    c.getAssignedSalesman() != null ? c.getAssignedSalesman().getFullName() : null,
                    c.isActive()
            );
        }
    }

    public record CreateCustomerRequest(
            @NotBlank(message = "Customer code is required") String code,
            @NotBlank(message = "Customer name is required") String name,
            @NotNull(message = "Customer type is required") CustomerType customerType,
            String gstin,
            String pan,
            String contactPerson,
            @NotBlank(message = "State is required") String state,
            @NotBlank(message = "State code is required") String stateCode,
            String phone,
            String email,
            @DecimalMin(value = "0.00", message = "Credit limit cannot be negative") BigDecimal creditLimit,
            Long assignedSalesmanId,
            String addressLine1,
            String shippingAddress,
            String city,
            String pincode,
            String country,
            String paymentTerms
    ) {
        public CreateCustomerRequest(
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
                String addressLine1,
                String city,
                String pincode
        ) {
            this(code, name, customerType, gstin, null, null, state, stateCode, phone, email,
                    creditLimit, assignedSalesmanId, addressLine1, addressLine1, city, pincode, "India", "Net 30");
        }
    }

    public record CustomerPriceRequest(
            @NotNull(message = "Product is required") Long productId,
            Long packSizeId,
            @NotNull(message = "Custom price is required")
            @DecimalMin(value = "0.00", message = "Price cannot be negative") BigDecimal customPrice,
            @NotNull(message = "Effective from date is required") LocalDate effectiveFrom,
            LocalDate effectiveTo
    ) {
        public CustomerPriceRequest(Long productId, BigDecimal customPrice, LocalDate effectiveFrom, LocalDate effectiveTo) {
            this(productId, null, customPrice, effectiveFrom, effectiveTo);
        }
    }

    public record CustomerPriceDto(
            Long id,
            Long customerId,
            Long productId,
            String productSku,
            String productName,
            Long packSizeId,
            String packLabel,
            BigDecimal customPrice,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            boolean active
    ) {
        public static CustomerPriceDto from(CustomerPrice cp) {
            return new CustomerPriceDto(
                    cp.getId(),
                    cp.getCustomer().getId(),
                    cp.getProduct().getId(),
                    cp.getProduct().getSku(),
                    cp.getProduct().getName(),
                    cp.getPackSize() != null ? cp.getPackSize().getId() : null,
                    cp.getPackSize() != null ? cp.getPackSize().getPackLabel() : null,
                    cp.getCustomPrice(),
                    cp.getEffectiveFrom(),
                    cp.getEffectiveTo(),
                    cp.isActive()
            );
        }
    }
}

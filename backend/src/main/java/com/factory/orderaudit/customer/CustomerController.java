package com.factory.orderaudit.customer;

import com.factory.orderaudit.common.ApiResponse;
import com.factory.orderaudit.pricing.PricingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.factory.orderaudit.customer.CustomerDtos.*;

@RestController
@RequestMapping("/api/customers")
@RequiredArgsConstructor
public class CustomerController {

    private final CustomerService customerService;
    private final PricingService pricingService;

    @GetMapping
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<List<CustomerDto>> listCustomers() {
        return ApiResponse.ok(customerService.listForCurrentUser());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<CustomerDto> getCustomer(@PathVariable Long id) {
        return ApiResponse.ok(CustomerDto.from(customerService.getByIdForCurrentUser(id)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CustomerDto> createCustomer(@Valid @RequestBody CreateCustomerRequest request) {
        return ApiResponse.ok("Customer created", customerService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CustomerDto> updateCustomer(@PathVariable Long id, @Valid @RequestBody CreateCustomerRequest request) {
        return ApiResponse.ok("Customer updated", customerService.update(id, request));
    }

    @PostMapping("/{id}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> addCustomPrice(@PathVariable Long id, @Valid @RequestBody CustomerPriceRequest request) {
        customerService.addCustomerPrice(id, request);
        return ApiResponse.ok("Customer price added", null);
    }

    @GetMapping("/{customerId}/price/{productId}")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<Map<String, BigDecimal>> resolvePrice(
            @PathVariable Long customerId,
            @PathVariable Long productId
    ) {
        customerService.getByIdForCurrentUser(customerId);
        BigDecimal price = pricingService.resolveUnitPrice(customerId, productId, LocalDate.now());
        return ApiResponse.ok(Map.of("unitPrice", price));
    }
}

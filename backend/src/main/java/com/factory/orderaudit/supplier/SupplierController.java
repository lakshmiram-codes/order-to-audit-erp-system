package com.factory.orderaudit.supplier;

import com.factory.orderaudit.common.ApiResponse;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/suppliers")
@RequiredArgsConstructor
public class SupplierController {

    private final SupplierRepository supplierRepository;

    public record SupplierDto(
            Long id,
            String code,
            String name,
            String gstin,
            String state,
            String stateCode,
            String phone,
            String email,
            String address,
            boolean active
    ) {
        public static SupplierDto from(Supplier s) {
            return new SupplierDto(s.getId(), s.getCode(), s.getName(), s.getGstin(),
                    s.getState(), s.getStateCode(), s.getPhone(), s.getEmail(), s.getAddress(), s.isActive());
        }
    }

    public record CreateSupplierRequest(
            @NotBlank String code,
            @NotBlank String name,
            String gstin,
            @NotBlank String state,
            @NotBlank String stateCode,
            String phone,
            String email,
            String address
    ) {}

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<SupplierDto>> list() {
        return ApiResponse.ok(supplierRepository.findAllByOrderByNameAsc().stream().map(SupplierDto::from).toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<SupplierDto> create(@Valid @RequestBody CreateSupplierRequest req) {
        if (supplierRepository.findByCode(req.code().trim()).isPresent()) {
            throw new BusinessException("Supplier code already exists: " + req.code());
        }
        Supplier s = new Supplier();
        s.setCode(req.code().trim());
        s.setName(req.name().trim());
        s.setGstin(req.gstin());
        s.setState(req.state().trim());
        s.setStateCode(req.stateCode().trim());
        s.setPhone(req.phone());
        s.setEmail(req.email());
        s.setAddress(req.address());
        return ApiResponse.ok("Supplier created", SupplierDto.from(supplierRepository.save(s)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<SupplierDto> get(@PathVariable Long id) {
        Supplier s = supplierRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found: " + id));
        return ApiResponse.ok(SupplierDto.from(s));
    }
}

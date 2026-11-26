package com.factory.orderaudit.supplier;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.common.GstValidation;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

import static com.factory.orderaudit.supplier.SupplierDtos.*;

@Service
@RequiredArgsConstructor
public class SupplierService {

    private final SupplierRepository supplierRepository;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<SupplierDto> list(String search, String category, Boolean active) {
        String q = (search != null && !search.isBlank()) ? search.trim().toLowerCase() : null;
        String cat = (category != null && !category.isBlank()) ? category.trim() : null;
        return supplierRepository.findAllByOrderByNameAsc().stream()
                .filter(s -> active == null || s.isActive() == active)
                .filter(s -> cat == null || (s.getSupplierCategory() != null && s.getSupplierCategory().equalsIgnoreCase(cat)))
                .filter(s -> q == null || matchesSearch(s, q))
                .map(SupplierDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public SupplierDto get(Long id) {
        Supplier s = supplierRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found: " + id));
        return SupplierDto.from(s);
    }

    @Transactional
    public SupplierDto create(CreateSupplierRequest req) {
        String code = req.code().trim();
        if (supplierRepository.findByCodeIgnoreCase(code).isPresent()) {
            throw new BusinessException("Supplier code already exists: " + code);
        }
        Supplier s = new Supplier();
        s.setCode(code);
        applyValidatedFields(s, req);
        Supplier saved = supplierRepository.save(s);
        auditService.log("SUPPLIER", saved.getId(), "CREATED",
                "Created supplier " + saved.getCode() + " (" + saved.getName() + ")");
        return SupplierDto.from(saved);
    }

    @Transactional
    public SupplierDto update(Long id, CreateSupplierRequest req) {
        Supplier s = supplierRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found: " + id));
        applyValidatedFields(s, req);
        s.setUpdatedAt(OffsetDateTime.now());
        Supplier saved = supplierRepository.save(s);
        auditService.log("SUPPLIER", saved.getId(), "UPDATED",
                "Updated supplier " + saved.getCode() + " (" + saved.getName() + ")");
        return SupplierDto.from(saved);
    }

    @Transactional
    public SupplierDto updateStatus(Long id, boolean active) {
        Supplier s = supplierRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found: " + id));
        s.setActive(active);
        s.setUpdatedAt(OffsetDateTime.now());
        Supplier saved = supplierRepository.save(s);
        auditService.log("SUPPLIER", saved.getId(), active ? "ACTIVATED" : "DEACTIVATED",
                "Supplier " + saved.getCode() + " active=" + active);
        return SupplierDto.from(saved);
    }

    private void applyValidatedFields(Supplier s, CreateSupplierRequest req) {
        String state = req.state().trim();
        String stateCode = GstValidation.normalizeStateCode(req.stateCode(), state);
        String gstin = GstValidation.validateGstin(req.gstin(), stateCode);
        String phone = GstValidation.validatePhone(req.phone());
        String email = GstValidation.validateEmail(req.email());
        String pincode = GstValidation.validatePincode(req.pincode());

        s.setName(req.name().trim());
        s.setGstin(gstin);
        s.setContactPerson(trimOrNull(req.contactPerson()));
        s.setState(state);
        s.setStateCode(stateCode);
        s.setPincode(pincode);
        s.setPhone(phone);
        s.setEmail(email);
        s.setAddress(trimOrNull(req.address()));
        s.setPaymentTerms(trimOrNull(req.paymentTerms()) != null ? trimOrNull(req.paymentTerms()) : "Net 30");
        s.setSupplierCategory(trimOrNull(req.supplierCategory()) != null
                ? trimOrNull(req.supplierCategory()).toUpperCase()
                : "RAW_MATERIAL");
    }

    private boolean matchesSearch(Supplier s, String q) {
        return containsIgnoreCase(s.getCode(), q)
                || containsIgnoreCase(s.getName(), q)
                || containsIgnoreCase(s.getContactPerson(), q)
                || containsIgnoreCase(s.getGstin(), q)
                || containsIgnoreCase(s.getPhone(), q);
    }

    private boolean containsIgnoreCase(String value, String q) {
        return value != null && value.toLowerCase().contains(q);
    }

    private String trimOrNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}

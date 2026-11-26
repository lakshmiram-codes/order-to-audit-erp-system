package com.factory.orderaudit.customer;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.common.GstValidation;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductPackSize;
import com.factory.orderaudit.product.ProductPackSizeRepository;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.user.RoleName;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

import static com.factory.orderaudit.customer.CustomerDtos.*;

@Service
@RequiredArgsConstructor
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final CustomerAddressRepository addressRepository;
    private final CustomerPriceRepository customerPriceRepository;
    private final ProductRepository productRepository;
    private final ProductPackSizeRepository packSizeRepository;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<CustomerDto> listForCurrentUser() {
        return listForCurrentUser(null, null, null);
    }

    @Transactional(readOnly = true)
    public List<CustomerDto> listForCurrentUser(String search, CustomerType customerType, Boolean active) {
        User user = userService.getCurrentUser();
        boolean isSalesmanOnly = user.getRoles().stream().allMatch(r -> r.getName() == RoleName.SALESMAN);
        List<Customer> base = isSalesmanOnly
                ? customerRepository.findByAssignedSalesmanIdOrderByNameAsc(user.getId())
                : customerRepository.findAllByOrderByNameAsc();

        String q = (search != null && !search.isBlank()) ? search.trim().toLowerCase() : null;
        return base.stream()
                .filter(c -> customerType == null || c.getCustomerType() == customerType)
                .filter(c -> active == null || c.isActive() == active)
                .filter(c -> q == null || matchesSearch(c, q))
                .map(CustomerDto::from)
                .toList();
    }

    private boolean matchesSearch(Customer c, String q) {
        return containsIgnoreCase(c.getCode(), q)
                || containsIgnoreCase(c.getName(), q)
                || containsIgnoreCase(c.getContactPerson(), q)
                || containsIgnoreCase(c.getGstin(), q)
                || containsIgnoreCase(c.getCity(), q)
                || containsIgnoreCase(c.getPhone(), q);
    }

    private boolean containsIgnoreCase(String value, String q) {
        return value != null && value.toLowerCase().contains(q);
    }

    @Transactional(readOnly = true)
    public Customer getById(Long id) {
        return customerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found: " + id));
    }

    @Transactional(readOnly = true)
    public Customer getByIdForCurrentUser(Long id) {
        Customer customer = getById(id);
        verifyCustomerAccess(customer);
        return customer;
    }

    public void verifyCustomerAccess(Customer customer) {
        User user = userService.getCurrentUser();
        boolean isSalesmanOnly = user.getRoles().stream().allMatch(r -> r.getName() == RoleName.SALESMAN);
        if (isSalesmanOnly) {
            if (customer.getAssignedSalesman() == null
                    || !customer.getAssignedSalesman().getId().equals(user.getId())) {
                throw new AccessDeniedException(
                        "Access denied: customer is not assigned to current salesman");
            }
        }
    }

    @Transactional
    public CustomerDto create(CreateCustomerRequest req) {
        String code = req.code().trim();
        if (customerRepository.findByCodeIgnoreCase(code).isPresent()) {
            throw new BusinessException("Customer code already exists: " + code);
        }
        Customer c = new Customer();
        c.setCode(code);
        applyValidatedFields(c, req);
        Customer saved = customerRepository.save(c);

        if (saved.getBillingAddress() != null && !saved.getBillingAddress().isBlank()) {
            CustomerAddress addr = new CustomerAddress();
            addr.setCustomer(saved);
            addr.setAddressType("BILLING");
            addr.setLine1(saved.getBillingAddress());
            addr.setCity(saved.getCity() != null ? saved.getCity() : "");
            addr.setState(saved.getState());
            addr.setPincode(saved.getPincode() != null ? saved.getPincode() : "000000");
            addr.setDefault(true);
            addressRepository.save(addr);
        }

        auditService.log("CUSTOMER", saved.getId(), "CREATED",
                "Created customer " + saved.getCode() + " (" + saved.getName() + ")");
        return CustomerDto.from(saved);
    }

    @Transactional
    public CustomerDto update(Long id, CreateCustomerRequest req) {
        Customer c = getById(id);
        applyValidatedFields(c, req);
        c.setUpdatedAt(OffsetDateTime.now());
        Customer saved = customerRepository.save(c);
        auditService.log("CUSTOMER", saved.getId(), "UPDATED",
                "Updated customer " + saved.getCode() + " (" + saved.getName() + ")");
        return CustomerDto.from(saved);
    }

    @Transactional
    public CustomerDto updateStatus(Long id, boolean active) {
        Customer c = getById(id);
        c.setActive(active);
        c.setUpdatedAt(OffsetDateTime.now());
        Customer saved = customerRepository.save(c);
        auditService.log("CUSTOMER", saved.getId(), active ? "ACTIVATED" : "DEACTIVATED",
                "Customer " + saved.getCode() + " active=" + active);
        return CustomerDto.from(saved);
    }

    @Transactional(readOnly = true)
    public List<CustomerPriceDto> listCustomerPrices(Long customerId) {
        getByIdForCurrentUser(customerId);
        return customerPriceRepository.findByCustomerIdOrderByEffectiveFromDescIdDesc(customerId).stream()
                .map(CustomerPriceDto::from)
                .toList();
    }

    @Transactional
    public CustomerPriceDto addCustomerPrice(Long customerId, CustomerPriceRequest req) {
        if (req.customPrice() == null || req.customPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Customer custom price cannot be negative");
        }
        GstValidation.validateDateRange(req.effectiveFrom(), req.effectiveTo());

        Customer customer = getById(customerId);
        Product product = productRepository.findById(req.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + req.productId()));

        ProductPackSize packSize = null;
        if (req.packSizeId() != null) {
            packSize = packSizeRepository.findById(req.packSizeId())
                    .orElseThrow(() -> new ResourceNotFoundException("Pack size not found: " + req.packSizeId()));
            if (!packSize.getProduct().getId().equals(product.getId())) {
                throw new BusinessException("Pack size does not belong to product " + product.getName());
            }
        }

        Long targetPackId = packSize != null ? packSize.getId() : null;
        for (CustomerPrice existing : customerPriceRepository
                .findByCustomerIdAndProductIdAndActiveTrueOrderByEffectiveFromDesc(customerId, product.getId())) {
            Long existingPackId = existing.getPackSize() != null ? existing.getPackSize().getId() : null;
            if (Objects.equals(existingPackId, targetPackId)
                    && GstValidation.rangesOverlap(
                            req.effectiveFrom(), req.effectiveTo(),
                            existing.getEffectiveFrom(), existing.getEffectiveTo())) {
                throw new BusinessException("Overlapping active customer price already exists for this scope and date range");
            }
        }

        CustomerPrice cp = new CustomerPrice();
        cp.setCustomer(customer);
        cp.setProduct(product);
        cp.setPackSize(packSize);
        cp.setCustomPrice(req.customPrice());
        cp.setEffectiveFrom(req.effectiveFrom());
        cp.setEffectiveTo(req.effectiveTo());
        cp.setActive(true);
        CustomerPrice saved = customerPriceRepository.save(cp);
        auditService.log("CUSTOMER_PRICE", saved.getId(), "CREATED",
                "Customer=" + customer.getCode() + " product=" + product.getSku() + " price=" + saved.getCustomPrice());
        return CustomerPriceDto.from(saved);
    }

    @Transactional
    public CustomerPriceDto updateCustomerPriceStatus(Long priceId, boolean active) {
        CustomerPrice cp = customerPriceRepository.findById(priceId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer price not found: " + priceId));
        if (active) {
            Long targetPackId = cp.getPackSize() != null ? cp.getPackSize().getId() : null;
            for (CustomerPrice existing : customerPriceRepository
                    .findByCustomerIdAndProductIdAndActiveTrueOrderByEffectiveFromDesc(
                            cp.getCustomer().getId(), cp.getProduct().getId())) {
                Long existingPackId = existing.getPackSize() != null ? existing.getPackSize().getId() : null;
                if (!existing.getId().equals(cp.getId())
                        && Objects.equals(existingPackId, targetPackId)
                        && GstValidation.rangesOverlap(
                                cp.getEffectiveFrom(), cp.getEffectiveTo(),
                                existing.getEffectiveFrom(), existing.getEffectiveTo())) {
                    throw new BusinessException("Cannot reactivate price: overlaps with another active customer price");
                }
            }
        }
        cp.setActive(active);
        CustomerPrice saved = customerPriceRepository.save(cp);
        auditService.log("CUSTOMER_PRICE", saved.getId(), active ? "ACTIVATED" : "DEACTIVATED",
                "Customer price active=" + active);
        return CustomerPriceDto.from(saved);
    }

    private void applyValidatedFields(Customer c, CreateCustomerRequest req) {
        String state = req.state().trim();
        String stateCode = GstValidation.normalizeStateCode(req.stateCode(), state);
        String gstin = GstValidation.validateGstin(req.gstin(), stateCode);
        String pan = GstValidation.validatePan(req.pan());
        String phone = GstValidation.validatePhone(req.phone());
        String email = GstValidation.validateEmail(req.email());
        String pincode = GstValidation.validatePincode(req.pincode());

        c.setName(req.name().trim());
        c.setCustomerType(req.customerType());
        c.setGstin(gstin);
        c.setPan(pan);
        c.setContactPerson(trimOrNull(req.contactPerson()));
        c.setState(state);
        c.setStateCode(stateCode);
        c.setPhone(phone);
        c.setEmail(email);
        c.setBillingAddress(trimOrNull(req.addressLine1()));
        c.setShippingAddress(trimOrNull(req.shippingAddress()) != null ? trimOrNull(req.shippingAddress()) : trimOrNull(req.addressLine1()));
        c.setCity(trimOrNull(req.city()));
        c.setPincode(pincode);
        c.setCountry(trimOrNull(req.country()) != null ? trimOrNull(req.country()) : "India");
        c.setPaymentTerms(trimOrNull(req.paymentTerms()) != null ? trimOrNull(req.paymentTerms()) : "Net 30");

        if (req.creditLimit() != null) {
            if (req.creditLimit().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("Credit limit cannot be negative");
            }
            c.setCreditLimit(req.creditLimit());
        } else if (c.getCreditLimit() == null) {
            c.setCreditLimit(BigDecimal.ZERO);
        }

        if (req.assignedSalesmanId() != null) {
            User salesman = userService.getById(req.assignedSalesmanId());
            boolean hasSalesmanRole = salesman.getRoles().stream().anyMatch(r -> r.getName() == RoleName.SALESMAN);
            if (!hasSalesmanRole) {
                throw new BusinessException("Assigned user does not hold SALESMAN role: " + salesman.getUsername());
            }
            c.setAssignedSalesman(salesman);
        } else {
            c.setAssignedSalesman(null);
        }
    }

    private String trimOrNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}

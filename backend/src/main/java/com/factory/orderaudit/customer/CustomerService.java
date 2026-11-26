package com.factory.orderaudit.customer;

import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.user.RoleName;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static com.factory.orderaudit.customer.CustomerDtos.*;

@Service
@RequiredArgsConstructor
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final CustomerAddressRepository addressRepository;
    private final CustomerPriceRepository customerPriceRepository;
    private final ProductRepository productRepository;
    private final UserService userService;

    @Transactional(readOnly = true)
    public List<CustomerDto> listForCurrentUser() {
        User user = userService.getCurrentUser();
        boolean isSalesmanOnly = user.getRoles().stream().allMatch(r -> r.getName() == RoleName.SALESMAN);
        List<Customer> customers = isSalesmanOnly
                ? customerRepository.findByAssignedSalesmanIdOrderByNameAsc(user.getId())
                : customerRepository.findAllByOrderByNameAsc();
        return customers.stream().map(CustomerDto::from).toList();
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
                throw new org.springframework.security.access.AccessDeniedException(
                        "Access denied: customer is not assigned to current salesman");
            }
        }
    }

    @Transactional
    public CustomerDto create(CreateCustomerRequest req) {
        if (customerRepository.findByCode(req.code().trim()).isPresent()) {
            throw new BusinessException("Customer code already exists: " + req.code());
        }
        Customer c = new Customer();
        c.setCode(req.code().trim());
        c.setName(req.name().trim());
        c.setCustomerType(req.customerType());
        c.setGstin(req.gstin());
        c.setState(req.state().trim());
        c.setStateCode(req.stateCode().trim());
        c.setPhone(req.phone());
        c.setEmail(req.email());
        c.setCreditLimit(req.creditLimit() != null ? req.creditLimit() : BigDecimal.ZERO);
        if (req.assignedSalesmanId() != null) {
            c.setAssignedSalesman(userService.getById(req.assignedSalesmanId()));
        }
        Customer saved = customerRepository.save(c);

        if (req.addressLine1() != null && !req.addressLine1().isBlank()) {
            CustomerAddress addr = new CustomerAddress();
            addr.setCustomer(saved);
            addr.setAddressType("BILLING");
            addr.setLine1(req.addressLine1().trim());
            addr.setCity(req.city() != null ? req.city().trim() : "");
            addr.setState(saved.getState());
            addr.setPincode(req.pincode() != null ? req.pincode().trim() : "000000");
            addr.setDefault(true);
            addressRepository.save(addr);
        }
        return CustomerDto.from(saved);
    }

    @Transactional
    public CustomerDto update(Long id, CreateCustomerRequest req) {
        Customer c = getById(id);
        c.setName(req.name().trim());
        c.setCustomerType(req.customerType());
        c.setGstin(req.gstin());
        c.setState(req.state().trim());
        c.setStateCode(req.stateCode().trim());
        c.setPhone(req.phone());
        c.setEmail(req.email());
        if (req.creditLimit() != null) {
            c.setCreditLimit(req.creditLimit());
        }
        if (req.assignedSalesmanId() != null) {
            c.setAssignedSalesman(userService.getById(req.assignedSalesmanId()));
        }
        c.setUpdatedAt(OffsetDateTime.now());
        return CustomerDto.from(customerRepository.save(c));
    }

    @Transactional
    public void addCustomerPrice(Long customerId, CustomerPriceRequest req) {
        Customer customer = getById(customerId);
        Product product = productRepository.findById(req.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + req.productId()));
        CustomerPrice cp = new CustomerPrice();
        cp.setCustomer(customer);
        cp.setProduct(product);
        cp.setCustomPrice(req.customPrice());
        cp.setEffectiveFrom(req.effectiveFrom());
        cp.setEffectiveTo(req.effectiveTo());
        cp.setActive(true);
        customerPriceRepository.save(cp);
    }
}

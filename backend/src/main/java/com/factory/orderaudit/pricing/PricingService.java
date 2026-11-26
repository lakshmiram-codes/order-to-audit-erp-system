package com.factory.orderaudit.pricing;

import com.factory.orderaudit.customer.CustomerPrice;
import com.factory.orderaudit.customer.CustomerPriceRepository;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductPrice;
import com.factory.orderaudit.product.ProductPriceRepository;
import com.factory.orderaudit.product.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class PricingService {

    private final CustomerPriceRepository customerPriceRepository;
    private final ProductPriceRepository productPriceRepository;
    private final ProductRepository productRepository;

    @Transactional(readOnly = true)
    public BigDecimal resolveUnitPrice(Long customerId, Long productId, LocalDate date) {
        LocalDate effectiveDate = date != null ? date : LocalDate.now();

        if (customerId != null) {
            for (CustomerPrice cp : customerPriceRepository
                    .findByCustomerIdAndProductIdAndActiveTrueOrderByEffectiveFromDesc(customerId, productId)) {
                if (!cp.getEffectiveFrom().isAfter(effectiveDate)
                        && (cp.getEffectiveTo() == null || !cp.getEffectiveTo().isBefore(effectiveDate))) {
                    return cp.getCustomPrice();
                }
            }
        }

        for (ProductPrice pp : productPriceRepository
                .findByProductIdAndActiveTrueOrderByEffectiveFromDesc(productId)) {
            if (!pp.getEffectiveFrom().isAfter(effectiveDate)
                    && (pp.getEffectiveTo() == null || !pp.getEffectiveTo().isBefore(effectiveDate))) {
                return pp.getUnitPrice();
            }
        }

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));
        return product.getBaseSellingPrice();
    }
}

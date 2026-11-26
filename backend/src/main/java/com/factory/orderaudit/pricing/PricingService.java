package com.factory.orderaudit.pricing;

import com.factory.orderaudit.customer.CustomerPrice;
import com.factory.orderaudit.customer.CustomerPriceRepository;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductPackSize;
import com.factory.orderaudit.product.ProductPackSizeRepository;
import com.factory.orderaudit.product.ProductPrice;
import com.factory.orderaudit.product.ProductPriceRepository;
import com.factory.orderaudit.product.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PricingService {

    private final CustomerPriceRepository customerPriceRepository;
    private final ProductPriceRepository productPriceRepository;
    private final ProductRepository productRepository;
    private final ProductPackSizeRepository packSizeRepository;

    @Transactional(readOnly = true)
    public BigDecimal resolveUnitPrice(Long customerId, Long productId, LocalDate date) {
        return resolveUnitPrice(customerId, productId, null, date);
    }

    @Transactional(readOnly = true)
    public BigDecimal resolveUnitPrice(Long customerId, Long productId, Long packSizeId, LocalDate date) {
        LocalDate effectiveDate = date != null ? date : LocalDate.now();

        if (customerId != null) {
            List<CustomerPrice> customerPrices = customerPriceRepository
                    .findByCustomerIdAndProductIdAndActiveTrueOrderByEffectiveFromDesc(customerId, productId);
            if (packSizeId != null) {
                for (CustomerPrice cp : customerPrices) {
                    if (cp.getPackSize() != null
                            && Objects.equals(cp.getPackSize().getId(), packSizeId)
                            && isEffectiveOn(cp.getEffectiveFrom(), cp.getEffectiveTo(), effectiveDate)) {
                        return cp.getCustomPrice();
                    }
                }
            }
            for (CustomerPrice cp : customerPrices) {
                if (cp.getPackSize() == null
                        && isEffectiveOn(cp.getEffectiveFrom(), cp.getEffectiveTo(), effectiveDate)) {
                    return cp.getCustomPrice();
                }
            }
        }

        List<ProductPrice> productPrices = productPriceRepository
                .findByProductIdAndActiveTrueOrderByEffectiveFromDesc(productId);
        if (packSizeId != null) {
            for (ProductPrice pp : productPrices) {
                if (pp.getPackSize() != null
                        && Objects.equals(pp.getPackSize().getId(), packSizeId)
                        && isEffectiveOn(pp.getEffectiveFrom(), pp.getEffectiveTo(), effectiveDate)) {
                    return pp.getUnitPrice();
                }
            }
        }
        for (ProductPrice pp : productPrices) {
            if (pp.getPackSize() == null
                    && isEffectiveOn(pp.getEffectiveFrom(), pp.getEffectiveTo(), effectiveDate)) {
                return pp.getUnitPrice();
            }
        }

        if (packSizeId != null) {
            ProductPackSize ps = packSizeRepository.findById(packSizeId)
                    .orElseThrow(() -> new ResourceNotFoundException("Pack size not found: " + packSizeId));
            return ps.getSellingPrice();
        }

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));
        return product.getBaseSellingPrice();
    }

    private boolean isEffectiveOn(LocalDate from, LocalDate to, LocalDate date) {
        return !from.isAfter(date) && (to == null || !to.isBefore(date));
    }
}

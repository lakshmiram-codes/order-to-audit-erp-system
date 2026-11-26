package com.factory.orderaudit.product;

import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static com.factory.orderaudit.product.ProductDtos.*;

@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final ProductPriceRepository productPriceRepository;
    private final UnitOfMeasureRepository unitRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryService inventoryService;

    @Transactional(readOnly = true)
    public List<ProductDto> listProducts() {
        return productRepository.findAll().stream()
                .map(p -> ProductDto.from(p, inventoryService.getAvailableStockForProduct(p.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public Product getById(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
    }

    @Transactional(readOnly = true)
    public ProductDto getDtoById(Long id) {
        Product p = getById(id);
        return ProductDto.from(p, inventoryService.getAvailableStockForProduct(p.getId()));
    }

    @Transactional
    public ProductDto createProduct(CreateProductRequest req) {
        if (productRepository.findBySku(req.sku().trim()).isPresent()) {
            throw new BusinessException("Product SKU already exists: " + req.sku());
        }
        String unit = req.unitCode().trim().toLowerCase();
        unitRepository.findById(unit)
                .orElseThrow(() -> new BusinessException("Unknown unit code: " + unit));

        Product p = new Product();
        p.setSku(req.sku().trim());
        p.setName(req.name().trim());
        p.setCategory(req.category().trim());
        p.setHsnCode(req.hsnCode().trim());
        p.setGstRate(req.gstRate());
        p.setBaseSellingPrice(req.baseSellingPrice());
        p.setUnitCode(unit);
        p.setPackWeightGrams(req.packWeightGrams());
        p.setPacketsPerCarton(req.packetsPerCarton() != null ? req.packetsPerCarton() : 20);
        p.setActive(true);
        Product saved = productRepository.save(p);

        InventoryItem fgItem = new InventoryItem();
        fgItem.setCode("FG-" + saved.getSku());
        fgItem.setName(saved.getName());
        fgItem.setItemType(InventoryItemType.FINISHED_GOOD);
        fgItem.setUnitCode(saved.getUnitCode());
        fgItem.setReorderLevel(new BigDecimal("20"));
        fgItem.setProduct(saved);
        InventoryItem savedItem = inventoryItemRepository.save(fgItem);
        inventoryService.ensureBalanceExists(savedItem);

        return ProductDto.from(saved, BigDecimal.ZERO);
    }

    @Transactional
    public ProductDto updateProduct(Long id, UpdateProductRequest req) {
        Product p = getById(id);
        p.setName(req.name().trim());
        p.setCategory(req.category().trim());
        p.setHsnCode(req.hsnCode().trim());
        p.setGstRate(req.gstRate());
        p.setBaseSellingPrice(req.baseSellingPrice());
        p.setPackWeightGrams(req.packWeightGrams());
        if (req.packetsPerCarton() != null) {
            p.setPacketsPerCarton(req.packetsPerCarton());
        }
        if (req.active() != null) {
            p.setActive(req.active());
        }
        p.setUpdatedAt(OffsetDateTime.now());
        Product saved = productRepository.save(p);
        return ProductDto.from(saved, inventoryService.getAvailableStockForProduct(saved.getId()));
    }

    @Transactional
    public void addPrice(Long productId, ProductPriceRequest req) {
        Product p = getById(productId);
        ProductPrice price = new ProductPrice();
        price.setProduct(p);
        price.setPriceListName(req.priceListName().trim());
        price.setUnitPrice(req.unitPrice());
        price.setEffectiveFrom(req.effectiveFrom());
        price.setEffectiveTo(req.effectiveTo());
        price.setActive(true);
        productPriceRepository.save(price);
    }

    @Transactional(readOnly = true)
    public List<UnitDto> listUnits() {
        return unitRepository.findAll().stream()
                .map(u -> new UnitDto(u.getCode(), u.getName(), u.getCategory(), u.getBaseUnitCode(), u.getConversionToBase()))
                .toList();
    }
}

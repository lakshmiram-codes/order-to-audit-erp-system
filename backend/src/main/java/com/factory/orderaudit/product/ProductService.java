package com.factory.orderaudit.product;

import com.factory.orderaudit.audit.AuditService;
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
    private final ProductPackSizeRepository packSizeRepository;
    private final ProductPriceRepository productPriceRepository;
    private final UnitOfMeasureRepository unitRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryService inventoryService;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<ProductDto> listProducts() {
        return productRepository.findAll().stream()
                .map(this::toProductDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public Product getById(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
    }

    @Transactional(readOnly = true)
    public ProductDto getDtoById(Long id) {
        return toProductDto(getById(id));
    }

    @Transactional(readOnly = true)
    public List<ProductPackSizeDto> listPackSizes(Long productId) {
        getById(productId);
        return packSizeRepository.findByProductIdAndActiveTrue(productId).stream()
                .map(ps -> new ProductPackSizeDto(
                        ps.getId(),
                        productId,
                        ps.getPackLabel(),
                        ps.getNetWeightGrams(),
                        ps.getPacketsPerCarton(),
                        ps.getSellingPrice(),
                        inventoryService.getAvailableStockForPackSize(productId, ps.getId()),
                        ps.isActive()
                )).toList();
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

        ProductPackSize defaultPack = new ProductPackSize();
        defaultPack.setProduct(saved);
        defaultPack.setPackLabel(saved.getPackWeightGrams() != null
                ? saved.getPackWeightGrams().stripTrailingZeros().toPlainString() + " g"
                : "Standard");
        defaultPack.setNetWeightGrams(saved.getPackWeightGrams() != null ? saved.getPackWeightGrams() : new BigDecimal("200"));
        defaultPack.setPacketsPerCarton(saved.getPacketsPerCarton());
        defaultPack.setSellingPrice(saved.getBaseSellingPrice());
        defaultPack.setActive(true);
        defaultPack = packSizeRepository.save(defaultPack);

        InventoryItem fgItem = new InventoryItem();
        fgItem.setCode("FG-" + saved.getSku());
        fgItem.setName(saved.getName());
        fgItem.setItemType(InventoryItemType.FINISHED_GOOD);
        fgItem.setUnitCode(saved.getUnitCode());
        fgItem.setReorderLevel(new BigDecimal("20"));
        fgItem.setProduct(saved);
        fgItem.setPackSize(defaultPack);
        InventoryItem savedItem = inventoryItemRepository.save(fgItem);
        inventoryService.ensureBalanceExists(savedItem);

        return toProductDto(saved);
    }

    @Transactional
    public ProductPackSizeDto addPackSize(Long productId, CreatePackSizeRequest req) {
        Product product = getById(productId);
        String label = req.packLabel().trim();
        boolean duplicate = packSizeRepository.findByProductIdAndActiveTrue(productId).stream()
                .anyMatch(ps -> ps.getPackLabel().equalsIgnoreCase(label));
        if (duplicate) {
            throw new BusinessException("Pack size already exists for product: " + label);
        }

        ProductPackSize ps = new ProductPackSize();
        ps.setProduct(product);
        ps.setPackLabel(label);
        ps.setNetWeightGrams(req.netWeightGrams());
        ps.setPacketsPerCarton(req.packetsPerCarton() != null ? req.packetsPerCarton() : product.getPacketsPerCarton());
        ps.setSellingPrice(req.sellingPrice());
        ps.setActive(true);
        ProductPackSize savedPack = packSizeRepository.save(ps);

        String slug = label.toUpperCase().replaceAll("[^A-Z0-9]+", "");
        String invCode = "FG-" + product.getSku() + "-" + slug;
        if (inventoryItemRepository.findByCode(invCode).isPresent()) {
            invCode = invCode + "-" + savedPack.getId();
        }

        InventoryItem fgItem = new InventoryItem();
        fgItem.setCode(invCode);
        fgItem.setName(product.getName() + " (" + label + ")");
        fgItem.setItemType(InventoryItemType.FINISHED_GOOD);
        fgItem.setUnitCode(product.getUnitCode());
        fgItem.setReorderLevel(new BigDecimal("20"));
        fgItem.setProduct(product);
        fgItem.setPackSize(savedPack);
        InventoryItem savedItem = inventoryItemRepository.save(fgItem);
        inventoryService.ensureBalanceExists(savedItem);

        auditService.log("PRODUCT_PACK_SIZE", savedPack.getId(), "CREATED",
                "Added pack size " + label + " for " + product.getName() + " price=" + savedPack.getSellingPrice());

        return new ProductPackSizeDto(
                savedPack.getId(),
                productId,
                savedPack.getPackLabel(),
                savedPack.getNetWeightGrams(),
                savedPack.getPacketsPerCarton(),
                savedPack.getSellingPrice(),
                BigDecimal.ZERO,
                savedPack.isActive()
        );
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
        return toProductDto(saved);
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

    private ProductDto toProductDto(Product p) {
        List<ProductPackSizeDto> packDtos = packSizeRepository.findByProductIdAndActiveTrue(p.getId()).stream()
                .map(ps -> new ProductPackSizeDto(
                        ps.getId(),
                        p.getId(),
                        ps.getPackLabel(),
                        ps.getNetWeightGrams(),
                        ps.getPacketsPerCarton(),
                        ps.getSellingPrice(),
                        inventoryService.getAvailableStockForPackSize(p.getId(), ps.getId()),
                        ps.isActive()
                )).toList();
        return ProductDto.from(p, inventoryService.getAvailableStockForProduct(p.getId()), packDtos);
    }
}

package com.factory.orderaudit.product;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.common.GstValidation;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import static com.factory.orderaudit.product.ProductDtos.*;

@Service
@RequiredArgsConstructor
public class ProductService {

    private static final Pattern HSN_PATTERN = Pattern.compile("^[0-9]{4,8}$");

    private final ProductRepository productRepository;
    private final ProductPackSizeRepository packSizeRepository;
    private final ProductPriceRepository productPriceRepository;
    private final UnitOfMeasureRepository unitRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryService inventoryService;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<ProductDto> listProducts() {
        return listProducts(null, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<ProductDto> listProducts(String search, String category, ProductType productType, Boolean active) {
        String q = (search != null && !search.isBlank()) ? search.trim().toLowerCase() : null;
        String cat = (category != null && !category.isBlank()) ? category.trim() : null;
        return productRepository.findAllByOrderByNameAsc().stream()
                .filter(p -> productType == null || p.getProductType() == productType)
                .filter(p -> cat == null || p.getCategory().equalsIgnoreCase(cat))
                .filter(p -> active == null || p.isActive() == active)
                .filter(p -> q == null
                        || p.getSku().toLowerCase().contains(q)
                        || p.getName().toLowerCase().contains(q)
                        || p.getHsnCode().toLowerCase().contains(q))
                .map(this::toProductDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<String> listCategories() {
        Set<String> categories = new LinkedHashSet<>(List.of(
                "Traditional Snacks",
                "Finished Goods",
                "Raw Materials",
                "Packaging Materials"
        ));
        productRepository.findAllByOrderByNameAsc().forEach(p -> categories.add(p.getCategory()));
        return List.copyOf(categories);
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
        return listPackSizes(productId, false);
    }

    @Transactional(readOnly = true)
    public List<ProductPackSizeDto> listPackSizes(Long productId, boolean includeInactive) {
        getById(productId);
        List<ProductPackSize> rows = includeInactive
                ? packSizeRepository.findByProductIdOrderByNetWeightGramsAscIdAsc(productId)
                : packSizeRepository.findByProductIdAndActiveTrue(productId);
        return rows.stream().map(ps -> toPackSizeDto(productId, ps)).toList();
    }

    @Transactional
    public ProductDto createProduct(CreateProductRequest req) {
        String sku = req.sku().trim();
        if (productRepository.findBySkuIgnoreCase(sku).isPresent()) {
            throw new BusinessException("Product SKU already exists: " + sku);
        }
        String unit = req.unitCode().trim().toLowerCase();
        unitRepository.findById(unit)
                .orElseThrow(() -> new BusinessException("Unknown unit code: " + unit));

        String hsn = validateHsnAndRates(req.hsnCode(), req.gstRate(), req.baseSellingPrice(), req.reorderLevel());
        ProductType productType = req.productType() != null ? req.productType() : ProductType.FINISHED_GOOD;
        BigDecimal reorder = req.reorderLevel() != null ? req.reorderLevel() : new BigDecimal("20.0000");

        Product p = new Product();
        p.setSku(sku);
        p.setName(req.name().trim());
        p.setCategory(req.category().trim());
        p.setProductType(productType);
        p.setDescription(req.description() != null && !req.description().isBlank() ? req.description().trim() : null);
        p.setHsnCode(hsn);
        p.setGstRate(req.gstRate());
        p.setBaseSellingPrice(req.baseSellingPrice());
        p.setUnitCode(unit);
        p.setPackWeightGrams(req.packWeightGrams());
        p.setPacketsPerCarton(req.packetsPerCarton() != null ? req.packetsPerCarton() : 20);
        p.setReorderLevel(reorder);
        p.setActive(true);
        Product saved = productRepository.save(p);

        if (productType == ProductType.FINISHED_GOOD) {
            ProductPackSize defaultPack = new ProductPackSize();
            defaultPack.setProduct(saved);
            defaultPack.setPackLabel(saved.getPackWeightGrams() != null
                    ? saved.getPackWeightGrams().stripTrailingZeros().toPlainString() + " g"
                    : "Standard");
            defaultPack.setNetWeightGrams(saved.getPackWeightGrams() != null ? saved.getPackWeightGrams() : new BigDecimal("200"));
            defaultPack.setUnitCode(saved.getUnitCode());
            defaultPack.setPacketsPerCarton(saved.getPacketsPerCarton());
            defaultPack.setSellingPrice(saved.getBaseSellingPrice());
            defaultPack.setActive(true);
            defaultPack = packSizeRepository.save(defaultPack);

            createLinkedInventoryItem(saved, defaultPack, InventoryItemType.FINISHED_GOOD,
                    "FG-" + saved.getSku(), saved.getName(), reorder);
        } else {
            InventoryItemType invType = productType == ProductType.RAW_MATERIAL
                    ? InventoryItemType.RAW_MATERIAL
                    : InventoryItemType.PACKAGING_MATERIAL;
            String prefix = productType == ProductType.RAW_MATERIAL ? "RM-" : "PKG-";
            createLinkedInventoryItem(saved, null, invType, prefix + saved.getSku(), saved.getName(), reorder);
        }

        auditService.log("PRODUCT", saved.getId(), "CREATED",
                "Created product " + saved.getSku() + " type=" + saved.getProductType());
        return toProductDto(saved);
    }

    @Transactional
    public ProductPackSizeDto addPackSize(Long productId, CreatePackSizeRequest req) {
        Product product = getById(productId);
        if (product.getProductType() != ProductType.FINISHED_GOOD) {
            throw new BusinessException("Pack sizes apply only to FINISHED_GOOD products");
        }
        String label = req.packLabel().trim();
        if (packSizeRepository.findByProductIdAndPackLabelIgnoreCase(productId, label).isPresent()) {
            throw new BusinessException("Pack size already exists for product: " + label);
        }
        if (req.sellingPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Pack size selling price cannot be negative");
        }
        String packUnit = (req.unitCode() != null && !req.unitCode().isBlank())
                ? req.unitCode().trim().toLowerCase()
                : product.getUnitCode();
        unitRepository.findById(packUnit)
                .orElseThrow(() -> new BusinessException("Unknown pack size unit code: " + packUnit));

        ProductPackSize ps = new ProductPackSize();
        ps.setProduct(product);
        ps.setPackLabel(label);
        ps.setNetWeightGrams(req.netWeightGrams());
        ps.setUnitCode(packUnit);
        ps.setPacketsPerCarton(req.packetsPerCarton() != null ? req.packetsPerCarton() : product.getPacketsPerCarton());
        ps.setSellingPrice(req.sellingPrice());
        ps.setActive(true);
        ProductPackSize savedPack = packSizeRepository.save(ps);

        String slug = label.toUpperCase().replaceAll("[^A-Z0-9]+", "");
        String invCode = "FG-" + product.getSku() + "-" + slug;
        if (inventoryItemRepository.findByCode(invCode).isPresent()) {
            invCode = invCode + "-" + savedPack.getId();
        }
        createLinkedInventoryItem(product, savedPack, InventoryItemType.FINISHED_GOOD,
                invCode, product.getName() + " (" + label + ")", product.getReorderLevel());

        auditService.log("PRODUCT_PACK_SIZE", savedPack.getId(), "CREATED",
                "Added pack size " + label + " for " + product.getName() + " price=" + savedPack.getSellingPrice());
        return toPackSizeDto(productId, savedPack);
    }

    @Transactional
    public ProductPackSizeDto updatePackSize(Long productId, Long packSizeId, UpdatePackSizeRequest req) {
        Product product = getById(productId);
        ProductPackSize ps = packSizeRepository.findById(packSizeId)
                .orElseThrow(() -> new ResourceNotFoundException("Pack size not found: " + packSizeId));
        if (!ps.getProduct().getId().equals(product.getId())) {
            throw new BusinessException("Pack size does not belong to product " + product.getName());
        }
        String label = req.packLabel().trim();
        packSizeRepository.findByProductIdAndPackLabelIgnoreCase(productId, label)
                .filter(existing -> !existing.getId().equals(packSizeId))
                .ifPresent(existing -> {
                    throw new BusinessException("Pack size already exists for product: " + label);
                });
        if (req.sellingPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Pack size selling price cannot be negative");
        }
        String packUnit = (req.unitCode() != null && !req.unitCode().isBlank())
                ? req.unitCode().trim().toLowerCase()
                : ps.getUnitCode();
        unitRepository.findById(packUnit)
                .orElseThrow(() -> new BusinessException("Unknown pack size unit code: " + packUnit));

        ps.setPackLabel(label);
        ps.setNetWeightGrams(req.netWeightGrams());
        ps.setUnitCode(packUnit);
        if (req.packetsPerCarton() != null) {
            ps.setPacketsPerCarton(req.packetsPerCarton());
        }
        ps.setSellingPrice(req.sellingPrice());
        if (req.active() != null) {
            ps.setActive(req.active());
        }
        ProductPackSize saved = packSizeRepository.save(ps);
        auditService.log("PRODUCT_PACK_SIZE", saved.getId(), "UPDATED",
                "Updated pack size " + label + " for " + product.getSku());
        return toPackSizeDto(productId, saved);
    }

    @Transactional
    public ProductPackSizeDto updatePackSizeStatus(Long productId, Long packSizeId, boolean active) {
        Product product = getById(productId);
        ProductPackSize ps = packSizeRepository.findById(packSizeId)
                .orElseThrow(() -> new ResourceNotFoundException("Pack size not found: " + packSizeId));
        if (!ps.getProduct().getId().equals(product.getId())) {
            throw new BusinessException("Pack size does not belong to product " + product.getName());
        }
        ps.setActive(active);
        ProductPackSize saved = packSizeRepository.save(ps);
        inventoryItemRepository.findByPackSizeId(packSizeId).ifPresent(item -> {
            item.setActive(active);
            item.setUpdatedAt(OffsetDateTime.now());
            inventoryItemRepository.save(item);
        });
        auditService.log("PRODUCT_PACK_SIZE", saved.getId(), active ? "ACTIVATED" : "DEACTIVATED",
                "Pack size " + saved.getPackLabel() + " active=" + active);
        return toPackSizeDto(productId, saved);
    }

    @Transactional
    public ProductDto updateProduct(Long id, UpdateProductRequest req) {
        Product p = getById(id);
        String hsn = validateHsnAndRates(req.hsnCode(), req.gstRate(), req.baseSellingPrice(), req.reorderLevel());

        p.setName(req.name().trim());
        p.setCategory(req.category().trim());
        if (req.productType() != null) {
            p.setProductType(req.productType());
        }
        if (req.description() != null) {
            p.setDescription(req.description().isBlank() ? null : req.description().trim());
        }
        p.setHsnCode(hsn);
        p.setGstRate(req.gstRate());
        p.setBaseSellingPrice(req.baseSellingPrice());
        p.setPackWeightGrams(req.packWeightGrams());
        if (req.packetsPerCarton() != null) {
            p.setPacketsPerCarton(req.packetsPerCarton());
        }
        if (req.reorderLevel() != null) {
            p.setReorderLevel(req.reorderLevel());
        }
        if (req.active() != null) {
            p.setActive(req.active());
        }
        p.setUpdatedAt(OffsetDateTime.now());
        Product saved = productRepository.save(p);
        auditService.log("PRODUCT", saved.getId(), "UPDATED",
                "Updated product " + saved.getSku() + " (" + saved.getName() + ")");
        return toProductDto(saved);
    }

    @Transactional
    public ProductDto updateStatus(Long id, boolean active) {
        Product p = getById(id);
        p.setActive(active);
        p.setUpdatedAt(OffsetDateTime.now());
        Product saved = productRepository.save(p);
        for (InventoryItem item : inventoryItemRepository.findByProductIdOrderByIdAsc(id)) {
            item.setActive(active);
            item.setUpdatedAt(OffsetDateTime.now());
            inventoryItemRepository.save(item);
        }
        auditService.log("PRODUCT", saved.getId(), active ? "ACTIVATED" : "DEACTIVATED",
                "Product " + saved.getSku() + " active=" + active);
        return toProductDto(saved);
    }

    @Transactional(readOnly = true)
    public List<ProductPriceDto> listPrices(Long productId) {
        getById(productId);
        return productPriceRepository.findByProductIdOrderByEffectiveFromDescIdDesc(productId).stream()
                .map(ProductPriceDto::from)
                .toList();
    }

    @Transactional
    public ProductPriceDto addPrice(Long productId, ProductPriceRequest req) {
        if (req.unitPrice() == null || req.unitPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Product price cannot be negative");
        }
        GstValidation.validateDateRange(req.effectiveFrom(), req.effectiveTo());

        Product p = getById(productId);
        ProductPackSize packSize = null;
        if (req.packSizeId() != null) {
            packSize = packSizeRepository.findById(req.packSizeId())
                    .orElseThrow(() -> new ResourceNotFoundException("Pack size not found: " + req.packSizeId()));
            if (!packSize.getProduct().getId().equals(p.getId())) {
                throw new BusinessException("Pack size does not belong to product " + p.getName());
            }
        }

        String listName = req.priceListName().trim().toUpperCase();
        Long targetPackId = packSize != null ? packSize.getId() : null;
        for (ProductPrice existing : productPriceRepository
                .findByProductIdAndActiveTrueOrderByEffectiveFromDesc(productId)) {
            Long existingPackId = existing.getPackSize() != null ? existing.getPackSize().getId() : null;
            if (existing.getPriceListName().equalsIgnoreCase(listName)
                    && Objects.equals(existingPackId, targetPackId)
                    && GstValidation.rangesOverlap(
                            req.effectiveFrom(), req.effectiveTo(),
                            existing.getEffectiveFrom(), existing.getEffectiveTo())) {
                throw new BusinessException("Overlapping active product price already exists for this scope and date range");
            }
        }

        ProductPrice price = new ProductPrice();
        price.setProduct(p);
        price.setPackSize(packSize);
        price.setPriceListName(listName);
        price.setUnitPrice(req.unitPrice());
        price.setEffectiveFrom(req.effectiveFrom());
        price.setEffectiveTo(req.effectiveTo());
        price.setActive(true);
        ProductPrice saved = productPriceRepository.save(price);
        auditService.log("PRODUCT_PRICE", saved.getId(), "CREATED",
                "Product=" + p.getSku() + " list=" + listName + " price=" + saved.getUnitPrice());
        return ProductPriceDto.from(saved);
    }

    @Transactional
    public ProductPriceDto updatePriceStatus(Long priceId, boolean active) {
        ProductPrice pp = productPriceRepository.findById(priceId)
                .orElseThrow(() -> new ResourceNotFoundException("Product price not found: " + priceId));
        if (active) {
            Long targetPackId = pp.getPackSize() != null ? pp.getPackSize().getId() : null;
            for (ProductPrice existing : productPriceRepository
                    .findByProductIdAndActiveTrueOrderByEffectiveFromDesc(pp.getProduct().getId())) {
                Long existingPackId = existing.getPackSize() != null ? existing.getPackSize().getId() : null;
                if (!existing.getId().equals(pp.getId())
                        && existing.getPriceListName().equalsIgnoreCase(pp.getPriceListName())
                        && Objects.equals(existingPackId, targetPackId)
                        && GstValidation.rangesOverlap(
                                pp.getEffectiveFrom(), pp.getEffectiveTo(),
                                existing.getEffectiveFrom(), existing.getEffectiveTo())) {
                    throw new BusinessException("Cannot reactivate price: overlaps with another active price");
                }
            }
        }
        pp.setActive(active);
        ProductPrice saved = productPriceRepository.save(pp);
        auditService.log("PRODUCT_PRICE", saved.getId(), active ? "ACTIVATED" : "DEACTIVATED",
                "Product price active=" + active);
        return ProductPriceDto.from(saved);
    }

    @Transactional(readOnly = true)
    public List<UnitDto> listUnits() {
        return unitRepository.findAll().stream()
                .map(u -> new UnitDto(u.getCode(), u.getName(), u.getCategory(), u.getBaseUnitCode(), u.getConversionToBase()))
                .toList();
    }

    private void createLinkedInventoryItem(
            Product product,
            ProductPackSize packSize,
            InventoryItemType itemType,
            String desiredCode,
            String name,
            BigDecimal reorderLevel
    ) {
        String code = desiredCode;
        if (inventoryItemRepository.findByCode(code).isPresent()) {
            code = code + "-" + product.getId();
        }
        InventoryItem item = new InventoryItem();
        item.setCode(code);
        item.setName(name);
        item.setItemType(itemType);
        item.setUnitCode(product.getUnitCode());
        item.setReorderLevel(reorderLevel != null ? reorderLevel : new BigDecimal("20"));
        item.setProduct(product);
        item.setPackSize(packSize);
        item.setActive(product.isActive());
        InventoryItem savedItem = inventoryItemRepository.save(item);
        inventoryService.ensureBalanceExists(savedItem);
    }

    private String validateHsnAndRates(String hsnCode, BigDecimal gstRate, BigDecimal basePrice, BigDecimal reorderLevel) {
        String hsn = hsnCode == null ? "" : hsnCode.trim();
        if (!HSN_PATTERN.matcher(hsn).matches()) {
            throw new BusinessException("Invalid HSN code (expected 4 to 8 digits): " + hsn);
        }
        if (gstRate == null || gstRate.compareTo(BigDecimal.ZERO) < 0 || gstRate.compareTo(new BigDecimal("100.00")) > 0) {
            throw new BusinessException("GST rate must be between 0 and 100%");
        }
        if (basePrice == null || basePrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Base selling price cannot be negative");
        }
        if (reorderLevel != null && reorderLevel.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Reorder level cannot be negative");
        }
        return hsn;
    }

    private ProductPackSizeDto toPackSizeDto(Long productId, ProductPackSize ps) {
        return new ProductPackSizeDto(
                ps.getId(),
                productId,
                ps.getPackLabel(),
                ps.getNetWeightGrams(),
                ps.getUnitCode(),
                ps.getPacketsPerCarton(),
                ps.getSellingPrice(),
                inventoryService.getAvailableStockForPackSize(productId, ps.getId()),
                ps.isActive()
        );
    }

    private ProductDto toProductDto(Product p) {
        List<ProductPackSizeDto> packDtos = packSizeRepository.findByProductIdAndActiveTrue(p.getId()).stream()
                .map(ps -> toPackSizeDto(p.getId(), ps))
                .toList();
        return ProductDto.from(p, inventoryService.getAvailableStockForProduct(p.getId()), packDtos);
    }
}

package com.factory.orderaudit.product;

import com.factory.orderaudit.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.factory.orderaudit.product.ProductDtos.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ProductController {

    private final ProductService productService;

    @GetMapping("/products")
    public ApiResponse<List<ProductDto>> listProducts(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) ProductType productType,
            @RequestParam(required = false) Boolean active
    ) {
        return ApiResponse.ok(productService.listProducts(search, category, productType, active));
    }

    @GetMapping("/products/categories")
    public ApiResponse<List<String>> listCategories() {
        return ApiResponse.ok(productService.listCategories());
    }

    @GetMapping("/products/{id}")
    public ApiResponse<ProductDto> getProduct(@PathVariable Long id) {
        return ApiResponse.ok(productService.getDtoById(id));
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductDto> createProduct(@Valid @RequestBody CreateProductRequest request) {
        return ApiResponse.ok("Product created", productService.createProduct(request));
    }

    @PutMapping("/products/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductDto> updateProduct(@PathVariable Long id, @Valid @RequestBody UpdateProductRequest request) {
        return ApiResponse.ok("Product updated", productService.updateProduct(id, request));
    }

    @PatchMapping("/products/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductDto> updateProductStatus(@PathVariable Long id, @RequestParam boolean active) {
        return ApiResponse.ok("Product status updated", productService.updateStatus(id, active));
    }

    @GetMapping("/products/{id}/prices")
    public ApiResponse<List<ProductPriceDto>> listPrices(@PathVariable Long id) {
        return ApiResponse.ok(productService.listPrices(id));
    }

    @PostMapping("/products/{id}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductPriceDto> addPrice(@PathVariable Long id, @Valid @RequestBody ProductPriceRequest request) {
        return ApiResponse.ok("Product price added", productService.addPrice(id, request));
    }

    @PatchMapping("/products/prices/{priceId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductPriceDto> togglePriceStatus(@PathVariable Long priceId, @RequestParam boolean active) {
        return ApiResponse.ok("Product price status updated", productService.updatePriceStatus(priceId, active));
    }

    @GetMapping("/products/{id}/pack-sizes")
    public ApiResponse<List<ProductPackSizeDto>> listPackSizes(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean includeInactive
    ) {
        return ApiResponse.ok(productService.listPackSizes(id, includeInactive));
    }

    @PostMapping("/products/{id}/pack-sizes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductPackSizeDto> addPackSize(
            @PathVariable Long id,
            @Valid @RequestBody CreatePackSizeRequest request
    ) {
        return ApiResponse.ok("Pack size added", productService.addPackSize(id, request));
    }

    @PutMapping("/products/{id}/pack-sizes/{packSizeId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductPackSizeDto> updatePackSize(
            @PathVariable Long id,
            @PathVariable Long packSizeId,
            @Valid @RequestBody UpdatePackSizeRequest request
    ) {
        return ApiResponse.ok("Pack size updated", productService.updatePackSize(id, packSizeId, request));
    }

    @PatchMapping("/products/{id}/pack-sizes/{packSizeId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductPackSizeDto> updatePackSizeStatus(
            @PathVariable Long id,
            @PathVariable Long packSizeId,
            @RequestParam boolean active
    ) {
        return ApiResponse.ok("Pack size status updated", productService.updatePackSizeStatus(id, packSizeId, active));
    }

    @GetMapping("/units")
    public ApiResponse<List<UnitDto>> listUnits() {
        return ApiResponse.ok(productService.listUnits());
    }
}

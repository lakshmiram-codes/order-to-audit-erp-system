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
    public ApiResponse<List<ProductDto>> listProducts() {
        return ApiResponse.ok(productService.listProducts());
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

    @PostMapping("/products/{id}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> addPrice(@PathVariable Long id, @Valid @RequestBody ProductPriceRequest request) {
        productService.addPrice(id, request);
        return ApiResponse.ok("Product price added", null);
    }

    @GetMapping("/units")
    public ApiResponse<List<UnitDto>> listUnits() {
        return ApiResponse.ok(productService.listUnits());
    }
}

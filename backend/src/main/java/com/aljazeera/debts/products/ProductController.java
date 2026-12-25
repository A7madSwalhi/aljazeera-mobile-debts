package com.aljazeera.debts.products;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The products and their prices (FR-03). A product is deactivated, never deleted. */
@RestController
@RequestMapping("/api/products")
class ProductController {

  private final ProductService products;

  ProductController(ProductService products) {
    this.products = products;
  }

  @GetMapping
  @Access(Permission.PRODUCTS_VIEW)
  ProductPage search(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(required = false) Long categoryId,
      @RequestParam(defaultValue = "") String brand,
      @RequestParam(defaultValue = "") String barcode,
      @RequestParam(required = false) Boolean active,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return products.search(q, categoryId, brand, barcode, active, page, size);
  }

  /** The answer has the number, to send the photo of the new product after it. */
  @PostMapping
  @Access(Permission.PRODUCTS_CREATE)
  @ResponseStatus(HttpStatus.CREATED)
  Created create(@RequestBody ProductRequest request, @AuthenticationPrincipal CurrentUser actor) {
    return new Created(products.create(actor.id(), request));
  }

  @PutMapping("/{id}")
  @Access(Permission.PRODUCTS_EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void update(
      @PathVariable Long id,
      @RequestBody ProductRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    products.update(actor.id(), id, request);
  }

  @PostMapping("/{id}/status")
  @Access(Permission.PRODUCTS_EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeStatus(
      @PathVariable Long id,
      @RequestBody StatusRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    products.changeStatus(actor.id(), id, request.active());
  }

  /**
   * One page as in {@link com.aljazeera.debts.common.PageView}.
   *
   * @param brands every brand in use, whatever the search, for the filter
   */
  record ProductPage(
      List<ProductView> items, int page, int size, long total, List<String> brands) {}

  record Created(Long id) {}

  record StatusRequest(boolean active) {}
}

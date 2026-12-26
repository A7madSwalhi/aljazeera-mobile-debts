package com.aljazeera.debts.products;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Finds the products of a new invoice, for whoever may create one (UC-04). */
@RestController
class ProductChoiceController {

  private final ProductService products;

  ProductChoiceController(ProductService products) {
    this.products = products;
  }

  /** Active products only, except the one with exactly this barcode. */
  @GetMapping("/api/invoices/products")
  @Access(Permission.INVOICES_CREATE)
  PageView<ProductChoice> search(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String barcode,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return products.searchChoices(q, barcode, page, size);
  }
}

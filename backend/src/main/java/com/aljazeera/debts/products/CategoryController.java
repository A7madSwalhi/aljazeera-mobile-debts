package com.aljazeera.debts.products;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The categories of the products (FR-03). Only an empty one can be deleted. */
@RestController
@RequestMapping("/api/categories")
class CategoryController {

  private final CategoryService categories;

  CategoryController(CategoryService categories) {
    this.categories = categories;
  }

  @GetMapping
  @Access(Permission.PRODUCTS_VIEW)
  List<CategoryView> list() {
    return categories.list();
  }

  @PostMapping
  @Access(Permission.PRODUCTS_CREATE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void create(@RequestBody CategoryRequest request, @AuthenticationPrincipal CurrentUser actor) {
    categories.create(actor.id(), request);
  }

  @PutMapping("/{id}")
  @Access(Permission.PRODUCTS_EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void update(
      @PathVariable Long id,
      @RequestBody CategoryRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    categories.update(actor.id(), id, request);
  }

  @DeleteMapping("/{id}")
  @Access(Permission.PRODUCTS_EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(@PathVariable Long id, @AuthenticationPrincipal CurrentUser actor) {
    categories.delete(actor.id(), id);
  }

  /**
   * @param updatedAt sent back with an edit, to notice one that was saved since
   */
  record CategoryView(Long id, String name, boolean card, long productCount, Instant updatedAt) {}
}

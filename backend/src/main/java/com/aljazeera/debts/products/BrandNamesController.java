package com.aljazeera.debts.products;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The names that find the products of each brand (FR-24). */
@RestController
@RequestMapping("/api/brand-names")
class BrandNamesController {

  private final BrandNamesService brandNames;

  BrandNamesController(BrandNamesService brandNames) {
    this.brandNames = brandNames;
  }

  @GetMapping
  @Access(Permission.ADMIN)
  List<BrandNamesView> list() {
    return brandNames.list();
  }

  /** Answers with all the brands as saved, ready for the next change. */
  @PutMapping
  @Access(Permission.ADMIN)
  List<BrandNamesView> update(
      @RequestBody BrandNamesRequest request, @AuthenticationPrincipal CurrentUser actor) {
    return brandNames.update(actor.id(), request);
  }

  /**
   * @param names with a comma between them, or empty
   * @param version to send back with the change
   * @param used false when no product has this brand any more
   */
  record BrandNamesView(String brand, String names, int version, boolean used) {}
}

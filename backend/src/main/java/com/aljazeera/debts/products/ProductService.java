package com.aljazeera.debts.products;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.common.SeenValues;
import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.products.ProductController.ProductPage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finding, adding, editing and stopping products (UC-03). A change locks the table and then the row
 * of the category. A change of a category never waits for a product, so the two cannot block each
 * other.
 */
@Service
class ProductService {

  /** No row has it: the numbers start from 1. */
  private static final long NOT_SAVED_YET = 0;

  /**
   * @param updatedAt for the next edit from the same form, which may stay open for its photo
   */
  record Saved(Long id, Instant updatedAt) {}

  /** The checked values of a request. An empty optional field is null. */
  private record Details(
      Category category,
      String name,
      String brand,
      String barcode,
      BigDecimal faceValue,
      BigDecimal defaultPrice) {}

  private final ProductRepository products;
  private final CategoryRepository categories;
  private final ImageStore images;
  private final AuditService auditService;
  private final Clock clock;

  ProductService(
      ProductRepository products,
      CategoryRepository categories,
      ImageStore images,
      AuditService auditService,
      Clock clock) {
    this.products = products;
    this.categories = categories;
    this.images = images;
    this.auditService = auditService;
    this.clock = clock;
  }

  /** The products in the order they were added. {@link ProductFilter} explains the parameters. */
  @Transactional(readOnly = true)
  ProductPage search(
      String q, Long categoryId, String brand, String barcode, Boolean active, int page, int size) {
    ProductFilter filter =
        new ProductFilter(
            q, categoryId, TypedText.clean(brand), TypedText.toNumberText(barcode), active);
    PageView<ProductView> found = PageView.of(find(filter, page, size).map(ProductView::of));
    return new ProductPage(
        found.items(), found.page(), found.size(), found.total(), products.findBrands());
  }

  /**
   * The products for a new invoice, found by the same rules. Only a barcode also finds a stopped
   * one, or the seller would think that it is unknown.
   */
  @Transactional(readOnly = true)
  PageView<ProductChoice> searchChoices(String q, String barcode, int page, int size) {
    String wanted = TypedText.toNumberText(barcode);
    ProductFilter filter =
        new ProductFilter(q, null, "", wanted, wanted.isEmpty() ? Boolean.TRUE : null);
    return PageView.of(find(filter, page, size).map(ProductChoice::of));
  }

  private Page<Product> find(ProductFilter filter, int page, int size) {
    Pageable request = PageView.request(page, size);
    return products.findAll(
        filter, PageRequest.of(request.getPageNumber(), request.getPageSize(), Sort.by("id")));
  }

  @Transactional
  Saved create(Long actorId, ProductRequest request) {
    products.lockTable();
    Details details = check(request);
    refuseIfTaken(details, NOT_SAVED_YET);
    Product product =
        products.save(
            new Product(
                details.category(),
                details.name(),
                details.brand(),
                details.barcode(),
                details.faceValue(),
                details.defaultPrice(),
                clock.instant()));
    record(
        actorId,
        AuditAction.CREATE,
        product,
        AuditValues.none(),
        describe(product).with("active", product.isActive()));
    return new Saved(product.getId(), product.getUpdatedAt());
  }

  @Transactional
  Saved update(Long actorId, Long id, ProductRequest request) {
    SeenValues.require(request.updatedAt());
    Product product = lock(id);
    Details details = check(request);
    // First, so that a retry after a lost answer succeeds
    if (isSaved(details, product)) {
      return new Saved(id, product.getUpdatedAt());
    }
    SeenValues.refuseIfChanged(
        request.updatedAt(),
        product.getUpdatedAt(),
        "PRODUCT_CHANGED",
        "عدّل مستخدم آخر هذه السلعة بعد أن فتحتها، ولم يُحفظ تعديلك.",
        ProductView.of(product));
    refuseIfTaken(details, id);
    AuditValues before = describe(product);
    product.edit(
        details.category(),
        details.name(),
        details.brand(),
        details.barcode(),
        details.faceValue(),
        details.defaultPrice(),
        clock.instant());
    record(actorId, AuditAction.UPDATE, product, before, describe(product));
    return new Saved(id, product.getUpdatedAt());
  }

  /** Asking for the status that the product already has changes nothing. */
  @Transactional
  void changeStatus(Long actorId, Long id, boolean active) {
    Product product = lock(id);
    if (product.isActive() == active) {
      return;
    }
    product.setActive(active);
    record(
        actorId,
        active ? AuditAction.ACTIVATE : AuditAction.DEACTIVATE,
        product,
        AuditValues.of("active", !active),
        AuditValues.of("active", active));
  }

  /** The file name of the photo, for {@link ImageStore}. Empty when there is none. */
  @Transactional(readOnly = true)
  Optional<String> findImage(Long id) {
    return Optional.ofNullable(find(id).getImagePath());
  }

  @Transactional
  void saveImage(Long actorId, Long id, ProductImage image) {
    Product product = lock(id);
    changeImage(actorId, product, images.save(image));
  }

  /** Removing the photo of a product without one changes nothing. */
  @Transactional
  void removeImage(Long actorId, Long id) {
    changeImage(actorId, lock(id), null);
  }

  private void changeImage(Long actorId, Product product, String image) {
    String old = product.getImagePath();
    if (old != null) {
      images.deleteAfterCommit(old);
    }
    product.setImagePath(image);
    record(
        actorId,
        AuditAction.UPDATE,
        product,
        AuditValues.of("image", old),
        AuditValues.of("image", image));
  }

  private Product lock(Long id) {
    products.lockTable();
    return find(id);
  }

  private Product find(Long id) {
    return products
        .findById(id)
        .orElseThrow(
            () -> new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "السلعة غير موجودة"));
  }

  private Details check(ProductRequest request) {
    String name = TypedText.clean(request.name());
    String brand = TypedText.clean(request.brand());
    String barcode = TypedText.toNumberText(request.barcode());
    // Until the end nobody deletes it or changes its card option
    Optional<Category> category =
        Optional.ofNullable(request.categoryId()).flatMap(categories::findByIdForShare);
    boolean card = category.filter(Category::isCard).isPresent();
    new FieldErrors()
        .add("name", ProductRules.checkName(name))
        .add("categoryId", checkCategory(request, category))
        .add("defaultPrice", ProductRules.checkPrice(request.defaultPrice()))
        .add("brand", ProductRules.checkBrand(brand))
        .add(
            "faceValue", card ? ProductRules.checkFaceValue(request.faceValue()) : Optional.empty())
        .add("barcode", ProductRules.checkBarcode(barcode))
        .throwIfAny();
    return new Details(
        category.orElseThrow(),
        name,
        brand.isEmpty() ? null : brand,
        barcode.isEmpty() ? null : barcode,
        card ? TypedAmount.parse(request.faceValue()).orElseThrow() : null,
        TypedAmount.parse(request.defaultPrice()).orElseThrow());
  }

  /** Only after the lock of the table, or another product could take the name after the check. */
  private void refuseIfTaken(Details details, long id) {
    if (products.existsByNameAndIdNot(details.name(), id)) {
      throw taken("PRODUCT_NAME_TAKEN", "name", "توجد سلعة بهذا الاسم");
    }
    if (details.barcode() != null && products.existsByBarcodeAndIdNot(details.barcode(), id)) {
      throw taken("BARCODE_TAKEN", "barcode", "هذا الباركود مستخدم لسلعة أخرى");
    }
  }

  private static boolean isSaved(Details details, Product product) {
    return details.category().getId().equals(product.getCategory().getId())
        && details.name().equals(product.getName())
        && Objects.equals(details.brand(), product.getBrand())
        && Objects.equals(details.barcode(), product.getBarcode())
        && sameAmount(details.faceValue(), product.getFaceValue())
        && sameAmount(details.defaultPrice(), product.getDefaultPrice());
  }

  /** Not equals, for which 5 and 5.000 differ. */
  private static boolean sameAmount(BigDecimal one, BigDecimal other) {
    return one == null || other == null ? one == other : one.compareTo(other) == 0;
  }

  private static Optional<String> checkCategory(
      ProductRequest request, Optional<Category> category) {
    if (category.isPresent()) {
      return Optional.empty();
    }
    return Optional.of(
        request.categoryId() == null ? "اختر التصنيف" : "التصنيف غير موجود. اختر تصنيفًا آخر");
  }

  private static ApiException taken(String code, String field, String message) {
    return new ApiException(HttpStatus.CONFLICT, code, message, Map.of(field, message));
  }

  private static AuditValues describe(Product product) {
    return AuditValues.of("name", product.getName())
        .with("categoryName", product.getCategory().getName())
        .with("brand", product.getBrand())
        .with("barcode", product.getBarcode())
        .with("faceValue", product.getFaceValue())
        .with("defaultPrice", product.getDefaultPrice());
  }

  private void record(
      Long actorId, AuditAction action, Product product, AuditValues before, AuditValues after) {
    auditService.record(
        AuditActor.user(actorId), action, AuditEntityType.PRODUCT, product.getId(), before, after);
  }
}

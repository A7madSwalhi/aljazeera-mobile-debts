package com.aljazeera.debts.products;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.SeenValues;
import com.aljazeera.debts.products.CategoryController.CategoryView;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The categories and the two rules that depend on their products: deleting, and BR-24. */
@Service
class CategoryService {

  private static final int MAX_NAME = 100;

  /** Of an edit that was refused, with the moment that lets the next one through. */
  private record Current(String name, boolean card, Instant updatedAt) {}

  private final CategoryRepository categories;
  private final AuditService auditService;
  private final Clock clock;

  CategoryService(CategoryRepository categories, AuditService auditService, Clock clock) {
    this.categories = categories;
    this.auditService = auditService;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  List<CategoryView> list() {
    return categories.findAllWithProductCount();
  }

  @Transactional
  void create(Long actorId, CategoryRequest request) {
    String name = checkName(request);
    categories.lockTable();
    Category category = save(new Category(name, request.card(), clock.instant()));
    record(actorId, AuditAction.CREATE, category, AuditValues.none(), describe(category));
  }

  @Transactional
  void update(Long actorId, Long id, CategoryRequest request) {
    SeenValues.require(request.updatedAt());
    String name = checkName(request);
    Category category = lock(id);
    // First, so that a retry after a lost answer succeeds
    if (category.getName().equals(name) && category.isCard() == request.card()) {
      return;
    }
    SeenValues.refuseIfChanged(
        request.updatedAt(),
        category.getUpdatedAt(),
        "CATEGORY_CHANGED",
        "عدّل مستخدم آخر هذا التصنيف بعد أن فتحته، ولم يُحفظ تعديلك.",
        new Current(category.getName(), category.isCard(), category.getUpdatedAt()));
    if (category.isCard() != request.card()) {
      refuseWithProducts(id, "لا يتغير خيار بطاقات الشحن لتصنيف فيه سلع");
    }
    AuditValues before = describe(category);
    category.edit(name, request.card(), clock.instant());
    save(category);
    record(actorId, AuditAction.UPDATE, category, before, describe(category));
  }

  @Transactional
  void delete(Long actorId, Long id) {
    Category category = lock(id);
    refuseWithProducts(id, "لا يُحذف تصنيف فيه سلع");
    categories.delete(category);
    record(actorId, AuditAction.DELETE, category, describe(category), AuditValues.none());
  }

  private static String checkName(CategoryRequest request) {
    String name = request.name() == null ? "" : request.name().strip();
    Optional<String> error = Optional.empty();
    if (name.isEmpty()) {
      error = Optional.of("اكتب اسم التصنيف");
    } else if (name.length() > MAX_NAME) {
      error = Optional.of("الاسم 100 حرف على الأكثر");
    }
    new FieldErrors().add("name", error).throwIfAny();
    return name;
  }

  private Category lock(Long id) {
    categories.lockTable();
    return categories
        .findByIdForUpdate(id)
        .orElseThrow(() ->
            new ApiException(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", "التصنيف غير موجود"));
  }

  /** Only after {@link #lock}, or a product could arrive after the count. */
  private void refuseWithProducts(Long id, String reason) {
    long products = categories.countProducts(id);
    if (products > 0) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "CATEGORY_NOT_EMPTY",
          "%s. عدد السلع: %d".formatted(reason, products));
    }
  }

  /** Written at once: the database decides whether the name is free. */
  private Category save(Category category) {
    try {
      return categories.saveAndFlush(category);
    } catch (DataIntegrityViolationException e) {
      String message = "يوجد تصنيف بهذا الاسم";
      throw new ApiException(
          HttpStatus.CONFLICT, "CATEGORY_NAME_TAKEN", message, Map.of("name", message));
    }
  }

  private static AuditValues describe(Category category) {
    return AuditValues.of("name", category.getName()).with("card", category.isCard());
  }

  private void record(
      Long actorId, AuditAction action, Category category, AuditValues before, AuditValues after) {
    auditService.record(
        AuditActor.user(actorId),
        action,
        AuditEntityType.CATEGORY,
        category.getId(),
        before,
        after);
  }
}

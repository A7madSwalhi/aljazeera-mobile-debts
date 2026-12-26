package com.aljazeera.debts.invoices;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.ConfirmationRequiredException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.Warning;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.products.Product;
import com.aljazeera.debts.products.ProductRepository;
import com.aljazeera.debts.users.User;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Selling on credit (UC-04). Everything is saved in one transaction or nothing is (NFR-02). It
 * locks the customer, then the request key, then the products by their number, always in this
 * order, so that two sales never wait for each other.
 */
@Service
class InvoiceService {

  /**
   * @param isNew false when an earlier request with the same key saved it
   */
  record Saved(Invoice invoice, boolean isNew) {}

  /** A line whose text was checked. */
  private record Line(Long productId, int quantity, BigDecimal unitPrice) {

    BigDecimal total() {
      return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }

    boolean isSavedAs(InvoiceItem item) {
      return item.getProduct().getId().equals(productId)
          && item.getQuantity() == quantity
          && item.getUnitPrice().compareTo(unitPrice) == 0;
    }
  }

  private final InvoiceRepository invoices;
  private final InvoiceItemRepository items;
  private final CustomerRepository customers;
  private final ProductRepository products;
  private final AuditService auditService;
  private final EntityManager entityManager;
  private final Clock clock;

  InvoiceService(
      InvoiceRepository invoices,
      InvoiceItemRepository items,
      CustomerRepository customers,
      ProductRepository products,
      AuditService auditService,
      EntityManager entityManager,
      Clock clock) {
    this.invoices = invoices;
    this.items = items;
    this.customers = customers;
    this.products = products;
    this.auditService = auditService;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  @Transactional
  Saved create(Long actorId, InvoiceRequest request) {
    List<Line> lines = checkTyped(request);
    Optional<Customer> customer = customers.findByIdForUpdate(request.customerId());
    Optional<Invoice> earlier = findEarlier(request.requestKey());
    // Before the checks below: what was allowed then may be stopped or past by now
    if (earlier.isPresent()) {
      return new Saved(sameOrRefuse(earlier.get(), actorId, request, lines), false);
    }
    // One moment for both, or they could fall on two days around midnight
    Instant now = clock.instant();
    LocalDate today = LocalDate.ofInstant(now, clock.getZone());
    Map<Long, Product> sold = lockProducts(lines);
    checkCurrent(request, customer, sold, today);
    warnOfPrices(request, lines, sold);
    Invoice invoice =
        invoices.save(
            new Invoice(
                request.requestKey(),
                customer.orElseThrow(),
                InvoiceType.SALE,
                today,
                request.dueDate(),
                total(lines),
                null,
                entityManager.getReference(User.class, actorId),
                now,
                null));
    List<InvoiceItem> saved =
        lines.stream().map(line -> saveItem(invoice, line, sold.get(line.productId()))).toList();
    auditService.record(
        AuditActor.user(actorId),
        AuditAction.CREATE,
        AuditEntityType.INVOICE,
        invoice.getId(),
        AuditValues.none(),
        describe(invoice, saved));
    return new Saved(invoice, true);
  }

  // ---- the same request again

  /** A second request with this key waits here until the first one ends, and then finds it. */
  private Optional<Invoice> findEarlier(UUID requestKey) {
    invoices.lockRequestKey(requestKey.toString());
    return invoices.findByRequestKey(requestKey);
  }

  /** The key alone is not enough: other content was never saved, and must not look saved. */
  private Invoice sameOrRefuse(
      Invoice earlier, Long actorId, InvoiceRequest request, List<Line> lines) {
    if (earlier.getCreatedBy().getId().equals(actorId)
        && earlier.getCustomer().getId().equals(request.customerId())
        && Objects.equals(earlier.getDueDate(), request.dueDate())
        && areSavedAs(lines, items.findByInvoiceIdOrderById(earlier.getId()))) {
      return earlier;
    }
    throw new ApiException(
        HttpStatus.CONFLICT,
        "REQUEST_KEY_USED",
        "حُفظت هذه الفاتورة سابقًا برقم %d وبمحتوى مختلف، ولم يُحفظ التعديل."
            .formatted(earlier.getInvoiceNo()));
  }

  private static boolean areSavedAs(List<Line> lines, List<InvoiceItem> saved) {
    if (lines.size() != saved.size()) {
      return false;
    }
    for (int i = 0; i < lines.size(); i++) {
      if (!lines.get(i).isSavedAs(saved.get(i))) {
        return false;
      }
    }
    return true;
  }

  // ---- checks

  /** What needs no database. The errors of a line are named as in items[0].quantity. */
  private static List<Line> checkTyped(InvoiceRequest request) {
    FieldErrors errors = new FieldErrors();
    errors.add("customerId", missing(request.customerId(), "اختر الزبون"));
    if (request.items().isEmpty()) {
      errors.add("items", Optional.of("أضف سلعة واحدة على الأقل"));
    }
    for (int i = 0; i < request.items().size(); i++) {
      InvoiceRequest.Item item = request.items().get(i);
      errors
          .add(field(i, "productId"), missing(item.productId(), "اختر السلعة"))
          .add(field(i, "quantity"), InvoiceRules.checkQuantity(item.quantity()))
          .add(field(i, "unitPrice"), InvoiceRules.checkUnitPrice(item.unitPrice()));
    }
    errors.throwIfAny();
    List<Line> lines =
        request.items().stream()
            .map(item ->
                new Line(
                    item.productId(),
                    InvoiceRules.parseQuantity(item.quantity()).orElseThrow(),
                    TypedAmount.parse(item.unitPrice()).orElseThrow()))
            .toList();
    // No line is larger than the total, because no price is negative
    errors.add("items", InvoiceRules.checkTotal(total(lines))).throwIfAny();
    return lines;
  }

  /** What may have changed since the form was opened. Only after the locks. */
  private static void checkCurrent(
      InvoiceRequest request,
      Optional<Customer> customer,
      Map<Long, Product> sold,
      LocalDate invoiceDate) {
    FieldErrors errors =
        new FieldErrors()
            .add("customerId", checkCustomer(customer))
            .add("dueDate", InvoiceRules.checkDueDate(request.dueDate(), invoiceDate));
    for (int i = 0; i < request.items().size(); i++) {
      Product product = sold.get(request.items().get(i).productId());
      errors.add(field(i, "productId"), checkProduct(Optional.ofNullable(product)));
    }
    errors.throwIfAny();
  }

  /** The price of a product now, for a page that showed an older one. */
  private record CurrentPrice(Long productId, BigDecimal listPrice) {}

  /**
   * BR-18, for an invoice of today. The products are locked, so what was confirmed is what is
   * saved. A line at the current price needs no question, whatever the page showed.
   */
  private static void warnOfPrices(
      InvoiceRequest request, List<Line> lines, Map<Long, Product> sold) {
    for (int i = 0; i < lines.size(); i++) {
      BigDecimal current = sold.get(lines.get(i).productId()).getDefaultPrice();
      if (lines.get(i).unitPrice().compareTo(current) != 0 && !request.confirmsPrice(i, current)) {
        throw new ConfirmationRequiredException(
            Warning.PRICE_DIFFERS,
            "لم تُحفظ الفاتورة، لأن سعر البيع يختلف عن سعر السلعة الحالي. راجع الفرق ثم أكّد.",
            Map.of("prices", currentPrices(sold)));
      }
    }
  }

  /** All of them, because another price may have changed too. */
  private static List<CurrentPrice> currentPrices(Map<Long, Product> sold) {
    return sold.values().stream()
        .map(product -> new CurrentPrice(product.getId(), product.getDefaultPrice()))
        .sorted(Comparator.comparing(CurrentPrice::productId))
        .toList();
  }

  private static Optional<String> checkCustomer(Optional<Customer> customer) {
    if (customer.isEmpty()) {
      return Optional.of("الزبون غير موجود. اختر زبونًا آخر");
    }
    return customer.get().isActive()
        ? Optional.empty()
        : Optional.of("هذا الزبون موقوف. فعّله أو اختر زبونًا آخر");
  }

  /** BR-13 */
  private static Optional<String> checkProduct(Optional<Product> product) {
    if (product.isEmpty()) {
      return Optional.of("السلعة غير موجودة. أزلها من الفاتورة");
    }
    return product.get().isActive()
        ? Optional.empty()
        : Optional.of("هذه السلعة موقوفة. أزلها من الفاتورة");
  }

  private static Optional<String> missing(Long id, String message) {
    return id == null ? Optional.of(message) : Optional.empty();
  }

  private static String field(int line, String name) {
    return "items[%d].%s".formatted(line, name);
  }

  // ---- saving

  private Map<Long, Product> lockProducts(List<Line> lines) {
    List<Long> ids = lines.stream().map(Line::productId).distinct().toList();
    return products.findAllByIdForShare(ids).stream()
        .collect(Collectors.toMap(Product::getId, Function.identity()));
  }

  private static BigDecimal total(List<Line> lines) {
    return lines.stream().map(Line::total).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /** The name and the price are copied, so a later change of the product changes nothing here. */
  private InvoiceItem saveItem(Invoice invoice, Line line, Product product) {
    return items.save(
        new InvoiceItem(
            invoice,
            product,
            product.getName(),
            null,
            line.quantity(),
            line.unitPrice(),
            product.getDefaultPrice()));
  }

  private static AuditValues describe(Invoice invoice, List<InvoiceItem> items) {
    return AuditValues.of("invoiceNo", invoice.getInvoiceNo())
        .with("type", invoice.getType())
        .with("customerId", invoice.getCustomer().getId())
        .with("customerName", invoice.getCustomer().getFullName())
        .with("invoiceDate", invoice.getInvoiceDate())
        .with("dueDate", invoice.getDueDate())
        .with("totalAmount", invoice.getTotalAmount())
        .with("items", items.stream().map(InvoiceService::describe).toList());
  }

  private static AuditValues describe(InvoiceItem item) {
    return AuditValues.of("productId", item.getProduct().getId())
        .with("description", item.getDescription())
        .with("quantity", item.getQuantity())
        .with("unitPrice", item.getUnitPrice())
        .with("listPrice", item.getListPrice())
        .with("lineTotal", item.getLineTotal());
  }
}

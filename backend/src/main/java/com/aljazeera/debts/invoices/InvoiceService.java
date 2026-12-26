package com.aljazeera.debts.invoices;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.ConfirmationRequiredException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.Warning;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.payments.Payment;
import com.aljazeera.debts.payments.PaymentMethod;
import com.aljazeera.debts.payments.PaymentRecorder;
import com.aljazeera.debts.payments.PaymentRecorder.Share;
import com.aljazeera.debts.payments.PaymentRepository;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Selling on credit (UC-04). Everything is saved in one transaction or nothing is (NFR-02). It
 * locks the customer, then the request key, then the products by their number, always in this
 * order, so that two sales never wait for each other. A first payment (FR-05) is part of the same
 * transaction, and its request key is the key of the invoice. So is the end of its draft (BR-26).
 */
@Service
class InvoiceService {

  private static final String FIRST_PAYMENT = "firstPayment.amount";

  /**
   * @param isNew false when an earlier request with the same key saved it
   */
  record Saved(Invoice invoice, Optional<Payment> firstPayment, boolean isNew) {}

  /** A request whose text was checked. */
  private record Typed(List<Line> lines, Optional<Paid> firstPayment) {

    BigDecimal total() {
      return lines.stream().map(Line::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
  }

  /** The first payment. */
  private record Paid(BigDecimal amount, PaymentMethod method) {

    boolean isSavedAs(Payment payment) {
      return payment.getAmount().compareTo(amount) == 0 && payment.getMethod() == method;
    }
  }

  /**
   * What makes an invoice the replacement of a wrong one (BR-10).
   *
   * @param voidWrong voids the wrong invoice at that moment, or refuses. Not called when the
   *     request was saved before
   */
  record Correction(Long wrongId, String reason, Function<Instant, Invoice> voidWrong) {

    boolean isSavedAs(Invoice wrong) {
      return wrong.getId().equals(wrongId) && reason.equals(wrong.getVoidReason());
    }
  }

  /** The copy of a product in the invoice (BR-02). */
  private record SoldAs(String description, BigDecimal listPrice) {}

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
  private final PaymentRepository payments;
  private final PaymentRecorder paymentRecorder;
  private final InvoiceDraftService drafts;
  private final AuditService auditService;
  private final EntityManager entityManager;
  private final Clock clock;

  InvoiceService(
      InvoiceRepository invoices,
      InvoiceItemRepository items,
      CustomerRepository customers,
      ProductRepository products,
      PaymentRepository payments,
      PaymentRecorder paymentRecorder,
      InvoiceDraftService drafts,
      AuditService auditService,
      EntityManager entityManager,
      Clock clock) {
    this.invoices = invoices;
    this.items = items;
    this.customers = customers;
    this.products = products;
    this.payments = payments;
    this.paymentRecorder = paymentRecorder;
    this.drafts = drafts;
    this.auditService = auditService;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  @Transactional
  Saved create(CurrentUser actor, InvoiceRequest request) {
    return save(actor, request, Optional.empty());
  }

  /** The same sale once more, right this time, in the transaction that voids the wrong one. */
  @Transactional(propagation = Propagation.MANDATORY)
  Saved replace(CurrentUser actor, InvoiceRequest request, Correction correction) {
    return save(actor, request, Optional.of(correction));
  }

  private Saved save(CurrentUser actor, InvoiceRequest request, Optional<Correction> correction) {
    Long actorId = actor.id();
    Typed typed = checkTyped(request);
    List<Line> lines = typed.lines();
    Optional<Customer> customer = customers.findByIdForUpdate(request.customerId());
    Optional<Invoice> earlier = findEarlier(request.requestKey());
    // Before the checks below: what was allowed then may be stopped or past by now
    if (earlier.isPresent()) {
      return sameOrRefuse(earlier.get(), actorId, request, typed, correction);
    }
    // One moment for both, or they could fall on two days around midnight
    Instant now = clock.instant();
    LocalDate today = LocalDate.ofInstant(now, clock.getZone());
    Optional<Invoice> wrong = correction.map(change -> change.voidWrong().apply(now));
    LocalDate date = dateOf(request, wrong, actor, today);
    boolean isPast = date.isBefore(today);
    boolean canChooseDate = wrong.isEmpty() && actor.can(Permission.ADMIN);
    Map<Long, Product> sold = lockProducts(lines);
    checkCurrent(request, customer, sold, date, today, canChooseDate);
    if (!isPast) {
      warnOfPrices(request, lines, sold);
    }
    Invoice invoice =
        invoices.save(
            new Invoice(
                request.requestKey(),
                customer.orElseThrow(),
                InvoiceType.SALE,
                date,
                request.dueDate(),
                typed.total(),
                null,
                entityManager.getReference(User.class, actorId),
                now,
                wrong.orElse(null)));
    Map<Long, SoldAs> recorded = isPast ? recordedIn(wrong) : Map.of();
    List<InvoiceItem> saved =
        lines.stream()
            .map(line -> {
              Product product = sold.get(line.productId());
              return saveItem(
                  invoice,
                  line,
                  product,
                  recorded.getOrDefault(product.getId(), copyOf(product, isPast)));
            })
            .toList();
    auditService.record(
        AuditActor.user(actorId),
        AuditAction.CREATE,
        AuditEntityType.INVOICE,
        invoice.getId(),
        AuditValues.none(),
        describeNew(invoice, saved));
    Optional<Payment> firstPayment = typed.firstPayment().map(paid -> savePayment(invoice, paid));
    // It was filled from a draft with the same key, which is finished now
    drafts.complete(actor, invoice);
    return new Saved(invoice, firstPayment, true);
  }

  // ---- the same request again

  /** A second request with this key waits here until the first one ends, and then finds it. */
  private Optional<Invoice> findEarlier(UUID requestKey) {
    invoices.lockRequestKey(requestKey.toString());
    Optional<Invoice> earlier = invoices.findByRequestKey(requestKey);
    if (earlier.isEmpty()) {
      payments.findByRequestKey(requestKey).ifPresent(InvoiceService::refuseKeyOfPayment);
    }
    return earlier;
  }

  /** Or that payment would look like the first payment of this invoice. */
  private static void refuseKeyOfPayment(Payment payment) {
    throw new ApiException(
        HttpStatus.CONFLICT,
        "REQUEST_KEY_USED",
        "حُفظت بهذا الطلب دفعة سابقًا بالإيصال R-%d، ولم تُحفظ الفاتورة."
            .formatted(payment.getReceiptNo()));
  }

  /** The key alone is not enough: other content was never saved, and must not look saved. */
  private Saved sameOrRefuse(
      Invoice earlier,
      Long actorId,
      InvoiceRequest request,
      Typed typed,
      Optional<Correction> correction) {
    // By the key and not by the invoice, which may have other payments by now
    Optional<Payment> firstPayment = payments.findByRequestKey(earlier.getRequestKey());
    Optional<Invoice> wrong = Optional.ofNullable(earlier.getReplaces());
    if (earlier.getCreatedBy().getId().equals(actorId)
        && earlier.getCustomer().getId().equals(request.customerId())
        && isDateOf(earlier, request)
        && Objects.equals(earlier.getDueDate(), request.dueDate())
        && areSavedAs(typed.lines(), items.findByInvoiceIdOrderById(earlier.getId()))
        && isSavedAs(typed.firstPayment(), firstPayment)
        && correction.isPresent() == wrong.isPresent()
        && correction.stream().allMatch(change -> change.isSavedAs(wrong.orElseThrow()))) {
      return new Saved(earlier, firstPayment, false);
    }
    throw new ApiException(
        HttpStatus.CONFLICT,
        "REQUEST_KEY_USED",
        "حُفظت هذه الفاتورة سابقًا برقم %d وبمحتوى مختلف، ولم يُحفظ التعديل."
            .formatted(earlier.getInvoiceNo()));
  }

  /** Without a date it is the day of the first save, or of the wrong invoice. */
  private boolean isDateOf(Invoice earlier, InvoiceRequest request) {
    Invoice wrong = earlier.getReplaces();
    LocalDate byDefault =
        wrong == null
            ? LocalDate.ofInstant(earlier.getCreatedAt(), clock.getZone())
            : wrong.getInvoiceDate();
    return earlier
        .getInvoiceDate()
        .equals(Objects.requireNonNullElse(request.invoiceDate(), byDefault));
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

  private static boolean isSavedAs(Optional<Paid> paid, Optional<Payment> saved) {
    return paid.isPresent() == saved.isPresent()
        && paid.stream().allMatch(typed -> typed.isSavedAs(saved.orElseThrow()));
  }

  // ---- checks

  /** What needs no database. The errors of a line are named as in items[0].quantity. */
  private static Typed checkTyped(InvoiceRequest request) {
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
    Optional<InvoiceRequest.FirstPayment> firstPayment =
        Optional.ofNullable(request.firstPayment());
    firstPayment.ifPresent(
        paid -> errors.add(FIRST_PAYMENT, InvoiceRules.checkFirstPayment(paid.amount())));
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
    Typed typed =
        new Typed(
            lines,
            firstPayment.map(
                paid -> new Paid(TypedAmount.parse(paid.amount()).orElseThrow(), paid.method())));
    errors.add("items", InvoiceRules.checkTotal(typed.total()));
    typed
        .firstPayment()
        .ifPresent(paid ->
            errors.add(
                FIRST_PAYMENT, InvoiceRules.checkFirstPayment(paid.amount(), typed.total())));
    errors.throwIfAny();
    return typed;
  }

  /**
   * The day of a sale, or of the wrong invoice: a correction does not move it. A day before today
   * is for an ADMIN only (BR-17). Only after the locks: the day may end while the request waits.
   */
  private static LocalDate dateOf(
      InvoiceRequest request, Optional<Invoice> wrong, CurrentUser actor, LocalDate today) {
    LocalDate date =
        wrong
            .map(Invoice::getInvoiceDate)
            .orElseGet(() -> Objects.requireNonNullElse(request.invoiceDate(), today));
    if (date.isBefore(today) && !actor.can(Permission.ADMIN)) {
      throw new ApiException(
          HttpStatus.FORBIDDEN,
          "ACCESS_DENIED",
          "%s فاتورة بتاريخ سابق لمن لديه صلاحية كاملة فقط."
              .formatted(wrong.isPresent() ? "تصحيح" : "تسجيل"));
    }
    return date;
  }

  /** What may have changed since the form was opened. Only after the locks. */
  private static void checkCurrent(
      InvoiceRequest request,
      Optional<Customer> customer,
      Map<Long, Product> sold,
      LocalDate date,
      LocalDate today,
      boolean canChooseDate) {
    FieldErrors errors =
        new FieldErrors()
            .add("customerId", checkCustomer(customer, date.isBefore(today), canChooseDate))
            .add("invoiceDate", checkSameDate(request.invoiceDate(), date))
            .add("invoiceDate", InvoiceRules.checkInvoiceDate(date, today))
            .add("dueDate", InvoiceRules.checkDueDate(request.dueDate(), date));
    for (int i = 0; i < request.items().size(); i++) {
      Product product = sold.get(request.items().get(i).productId());
      errors.add(field(i, "productId"), checkProduct(Optional.ofNullable(product)));
    }
    errors.throwIfAny();
  }

  /** The price of a product now, for a page that showed an older one. */
  private record CurrentPrice(Long productId, BigDecimal listPrice) {}

  /**
   * BR-18, only for an invoice of today. The products are locked, so what was confirmed is what is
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

  /** Only a correction has another date than the request, or it would be lost silently. */
  private static Optional<String> checkSameDate(LocalDate asked, LocalDate date) {
    return asked == null || asked.equals(date)
        ? Optional.empty()
        : Optional.of(
            "لا يتغير تاريخ الفاتورة في التصحيح. ألغِ الفاتورة وسجّل فاتورة جديدة بالتاريخ الصحيح");
  }

  /** The owner, beside BR-09: a stopped customer gets a debt only if it is from before today. */
  private static Optional<String> checkCustomer(
      Optional<Customer> customer, boolean isPast, boolean canChooseDate) {
    if (customer.isEmpty()) {
      return Optional.of("الزبون غير موجود. اختر زبونًا آخر");
    }
    if (customer.get().isActive() || isPast) {
      return Optional.empty();
    }
    return Optional.of(
        canChooseDate
            ? InvoiceRules.STOPPED_CUSTOMER_TODAY
            : "هذا الزبون موقوف. فعّله أو اختر زبونًا آخر");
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

  /** The name and the price are copied, so a later change of the product changes nothing here. */
  private InvoiceItem saveItem(Invoice invoice, Line line, Product product, SoldAs copy) {
    return items.save(
        new InvoiceItem(
            invoice,
            product,
            copy.description(),
            null,
            line.quantity(),
            line.unitPrice(),
            copy.listPrice()));
  }

  /** An ordinary payment of the same day, and all of it goes to this invoice. */
  private Payment savePayment(Invoice invoice, Paid paid) {
    return paymentRecorder.record(
        new Payment(
            invoice.getRequestKey(),
            invoice.getCustomer(),
            paid.amount(),
            paid.method(),
            invoice.getInvoiceDate(),
            null,
            invoice.getCreatedBy(),
            invoice.getCreatedAt(),
            null),
        List.of(new Share(invoice, paid.amount())));
  }

  /** What the product cost on a past day is not known from its price now. */
  private static SoldAs copyOf(Product product, boolean isPast) {
    return new SoldAs(product.getName(), isPast ? null : product.getDefaultPrice());
  }

  /** But the wrong invoice recorded it at the sale, for its own products. */
  private Map<Long, SoldAs> recordedIn(Optional<Invoice> wrong) {
    return wrong.stream()
        .flatMap(invoice -> items.findByInvoiceIdOrderById(invoice.getId()).stream())
        .collect(
            Collectors.toMap(
                item -> item.getProduct().getId(),
                item -> new SoldAs(item.getDescription(), item.getListPrice()),
                (first, second) -> first));
  }

  private static AuditValues describeNew(Invoice invoice, List<InvoiceItem> items) {
    AuditValues values = describe(invoice, items).with("invoiceNo", invoice.getInvoiceNo());
    Invoice wrong = invoice.getReplaces();
    return wrong == null
        ? values
        : values.with("replacesId", wrong.getId()).with("replacesNo", wrong.getInvoiceNo());
  }

  /** What a correction may change, for the log. */
  static AuditValues describe(Invoice invoice, List<InvoiceItem> items) {
    return AuditValues.of("type", invoice.getType())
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

package com.aljazeera.debts.invoices;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.invoices.InvoiceDraftView.DraftCustomer;
import com.aljazeera.debts.invoices.InvoiceDraftView.DraftItem;
import com.aljazeera.debts.invoices.InvoiceDraftView.DraftLine;
import com.aljazeera.debts.invoices.InvoiceDraftView.DraftPayment;
import com.aljazeera.debts.invoices.InvoiceDraftView.DraftUser;
import com.aljazeera.debts.products.Product;
import com.aljazeera.debts.products.ProductRepository;
import com.aljazeera.debts.users.User;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The invoices that are not finished (BR-26). A draft never touches a balance, so nothing here
 * locks a customer: it locks the request key, as an invoice does, and then the row of the draft.
 */
@Service
class InvoiceDraftService {

  /**
   * @param isNew false when an earlier request of the same form saved it
   */
  record Saved(Long id, boolean isNew) {}

  /** What a draft names, as it is now. */
  private record Named(Optional<Customer> customer, Map<Long, Product> products) {}

  private final InvoiceDraftRepository drafts;
  private final InvoiceRepository invoices;
  private final CustomerRepository customers;
  private final ProductRepository products;
  private final AuditService auditService;
  private final EntityManager entityManager;
  private final Clock clock;

  InvoiceDraftService(
      InvoiceDraftRepository drafts,
      InvoiceRepository invoices,
      CustomerRepository customers,
      ProductRepository products,
      AuditService auditService,
      EntityManager entityManager,
      Clock clock) {
    this.drafts = drafts;
    this.invoices = invoices;
    this.customers = customers;
    this.products = products;
    this.auditService = auditService;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  // ---- reading

  /** The last saved first. */
  @Transactional(readOnly = true)
  PageView<DraftLine> list(CurrentUser reader, Pageable page) {
    Page<InvoiceDraft> found =
        reader.can(Permission.ADMIN)
            ? drafts.findAllByOrderByUpdatedAtDescIdDesc(page)
            : drafts.findByCreatedByIdOrderByUpdatedAtDescIdDesc(reader.id(), page);
    List<Long> ids =
        found.stream()
            .map(draft -> draft.getContent().customerId())
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    Map<Long, Customer> named =
        customers.findByIdIn(ids).stream()
            .collect(Collectors.toMap(Customer::getId, Function.identity()));
    return PageView.of(found.map(draft -> line(draft, named)));
  }

  private static DraftLine line(InvoiceDraft draft, Map<Long, Customer> named) {
    DraftContent content = draft.getContent();
    return new DraftLine(
        draft.getId(),
        userOf(draft),
        draft.getUpdatedAt(),
        Optional.ofNullable(content.customerId())
            .map(named::get)
            .map(Customer::getFullName)
            .orElse(null),
        content.items().size(),
        content.total().orElse(null));
  }

  /** With the customer and the products as they are now, whatever they were in the draft. */
  @Transactional(readOnly = true)
  InvoiceDraftView read(CurrentUser reader, Long id) {
    InvoiceDraft draft = visible(reader, drafts.findById(id));
    DraftContent content = draft.getContent();
    Named named = name(content);
    return new InvoiceDraftView(
        draft.getId(),
        draft.getRequestKey(),
        draft.getVersion(),
        userOf(draft),
        draft.getCreatedAt(),
        draft.getUpdatedAt(),
        named.customer().map(InvoiceDraftService::customer).orElse(null),
        content.invoiceDate(),
        content.dueDate(),
        content.firstPayment() == null
            ? null
            : new DraftPayment(content.firstPayment().amount(), content.firstPayment().method()),
        content.items().stream()
            .map(item -> item(item, named.products().get(item.productId())))
            .toList());
  }

  private static DraftUser userOf(InvoiceDraft draft) {
    return new DraftUser(draft.getCreatedBy().getId(), draft.getCreatedBy().getFullName());
  }

  private static DraftCustomer customer(Customer customer) {
    return new DraftCustomer(
        customer.getId(), customer.getFullName(), customer.getPhone(), customer.isActive());
  }

  private static DraftItem item(DraftContent.Item item, Product product) {
    return new DraftItem(
        product.getId(),
        product.getName(),
        product.isActive(),
        item.quantity(),
        item.unitPrice(),
        item.listPrice() == null ? null : new BigDecimal(item.listPrice()),
        product.getDefaultPrice());
  }

  // ---- changing

  /**
   * One form has one draft: saving it again changes the same one, and the same content again
   * changes nothing. A form whose invoice was saved needs no draft, even if the answer was lost.
   */
  @Transactional
  Saved save(CurrentUser actor, InvoiceDraftRequest request) {
    DraftContent content = request.check();
    invoices.lockRequestKey(request.requestKey().toString());
    invoices.findByRequestKey(request.requestKey()).ifPresent(InvoiceDraftService::refuseSaved);
    Named named = name(content);
    checkNamed(content, named);
    Optional<InvoiceDraft> earlier = drafts.findByRequestKeyForUpdate(request.requestKey());
    if (earlier.isPresent()) {
      return change(actor, earlier.get(), request, content, named);
    }
    InvoiceDraft draft =
        drafts.save(
            new InvoiceDraft(
                request.requestKey(),
                content,
                entityManager.getReference(User.class, actor.id()),
                clock.instant()));
    record(actor, AuditAction.CREATE, draft, AuditValues.none(), describe(content, named));
    return new Saved(draft.getId(), true);
  }

  private Saved change(
      CurrentUser actor,
      InvoiceDraft draft,
      InvoiceDraftRequest request,
      DraftContent content,
      Named named) {
    if (!isVisible(actor, draft)) {
      throw keyOfAnother();
    }
    DraftContent before = draft.getContent();
    if (before.equals(content)) {
      return new Saved(draft.getId(), false);
    }
    if (!Objects.equals(request.version(), draft.getVersion())) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "DRAFT_CHANGED",
          "تغيّرت هذه المسودة في صفحة أخرى بعد أن فتحتها، ولم يُحفظ ما كتبته هنا.");
    }
    Instant now = clock.instant();
    // The clock of the device may have been set back
    draft.edit(content, now.isBefore(draft.getCreatedAt()) ? draft.getCreatedAt() : now);
    AuditValues after = describe(content, named);
    record(
        actor,
        AuditAction.UPDATE,
        draft,
        describe(before, name(before)),
        byAnother(actor, draft, after));
    return new Saved(draft.getId(), false);
  }

  @Transactional
  void delete(CurrentUser actor, Long id) {
    InvoiceDraft draft = visible(actor, drafts.findByIdForUpdate(id));
    remove(actor, draft, AuditValues.none());
  }

  /** The draft of this invoice, if there is one, goes in the transaction that saves the invoice. */
  @Transactional(propagation = Propagation.MANDATORY)
  void complete(CurrentUser actor, Invoice invoice) {
    Optional<InvoiceDraft> draft = drafts.findByRequestKeyForUpdate(invoice.getRequestKey());
    if (draft.isEmpty()) {
      return;
    }
    if (!isVisible(actor, draft.get())) {
      throw keyOfAnother();
    }
    remove(actor, draft.get(), AuditValues.of("invoiceNo", invoice.getInvoiceNo()));
  }

  private void remove(CurrentUser actor, InvoiceDraft draft, AuditValues after) {
    DraftContent content = draft.getContent();
    AuditValues before = byAnother(actor, draft, describe(content, name(content)));
    drafts.delete(draft);
    record(actor, AuditAction.DELETE, draft, before, after);
  }

  // ---- who sees it

  private static boolean isVisible(CurrentUser user, InvoiceDraft draft) {
    return user.can(Permission.ADMIN) || draft.getCreatedBy().getId().equals(user.id());
  }

  /** The same answer for the draft of another user, which must not tell that it exists. */
  private static InvoiceDraft visible(CurrentUser user, Optional<InvoiceDraft> draft) {
    return draft
        .filter(found -> isVisible(user, found))
        .orElseThrow(() ->
            new ApiException(
                HttpStatus.NOT_FOUND,
                "DRAFT_NOT_FOUND",
                "المسودة غير موجودة. ربما حُذفت أو حُفظت فاتورتها."));
  }

  private static ApiException keyOfAnother() {
    return new ApiException(
        HttpStatus.CONFLICT, "REQUEST_KEY_USED", "هذا الطلب مستخدم سابقًا، ولم يُحفظ شيء.");
  }

  private static void refuseSaved(Invoice invoice) {
    throw new ApiException(
        HttpStatus.CONFLICT,
        "DRAFT_COMPLETED",
        "حُفظت هذه الفاتورة سابقًا برقم %d، ولم تُحفظ المسودة.".formatted(invoice.getInvoiceNo()));
  }

  // ---- what it names

  private Named name(DraftContent content) {
    List<Long> ids = content.items().stream().map(DraftContent.Item::productId).toList();
    return new Named(
        Optional.ofNullable(content.customerId()).flatMap(customers::findById),
        products.findByIdIn(ids).stream()
            .collect(Collectors.toMap(Product::getId, Function.identity())));
  }

  /** A stopped one stays in the draft, and the form says so. The form has one line per product. */
  private static void checkNamed(DraftContent content, Named named) {
    FieldErrors errors = new FieldErrors();
    if (content.customerId() != null && named.customer().isEmpty()) {
      errors.add("customerId", Optional.of("الزبون غير موجود. اختر زبونًا آخر"));
    }
    Set<Long> seen = new HashSet<>();
    for (int i = 0; i < content.items().size(); i++) {
      Long id = content.items().get(i).productId();
      String field = "items[%d].productId".formatted(i);
      if (!named.products().containsKey(id)) {
        errors.add(field, Optional.of("السلعة غير موجودة. أزلها من الفاتورة"));
      } else if (!seen.add(id)) {
        errors.add(field, Optional.of("السلعة مكررة في المسودة"));
      }
    }
    errors.throwIfAny();
  }

  // ---- the log

  private static AuditValues describe(DraftContent content, Named named) {
    DraftContent.FirstPayment paid = content.firstPayment();
    return AuditValues.of("customerId", content.customerId())
        .with("customerName", named.customer().map(Customer::getFullName).orElse(null))
        .with("invoiceDate", content.invoiceDate())
        .with("dueDate", content.dueDate())
        .with(
            "firstPayment",
            paid == null
                ? null
                : AuditValues.of("amount", paid.amount()).with("method", paid.method()))
        .with(
            "items",
            content.items().stream()
                .map(item ->
                    AuditValues.of("productId", item.productId())
                        .with("description", named.products().get(item.productId()).getName())
                        .with("quantity", item.quantity())
                        .with("unitPrice", item.unitPrice())
                        .with("listPrice", item.listPrice()))
                .toList());
  }

  /** The log tells who did it. An ADMIN may do it to the draft of someone else. */
  private static AuditValues byAnother(CurrentUser actor, InvoiceDraft draft, AuditValues values) {
    User owner = draft.getCreatedBy();
    return owner.getId().equals(actor.id())
        ? values
        : values.with("ownerName", owner.getFullName());
  }

  private void record(
      CurrentUser actor,
      AuditAction action,
      InvoiceDraft draft,
      AuditValues before,
      AuditValues after) {
    auditService.record(
        AuditActor.user(actor.id()),
        action,
        AuditEntityType.INVOICE_DRAFT,
        draft.getId(),
        before,
        after);
  }
}

package com.aljazeera.debts.invoices;

import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.invoices.InvoiceDetails.Reference;
import com.aljazeera.debts.payments.Payment;
import com.aljazeera.debts.payments.PaymentAllocation;
import com.aljazeera.debts.payments.PaymentAllocationRepository;
import com.aljazeera.debts.payments.PaymentRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Reads one invoice for its page. */
@Service
class InvoiceDetailsService {

  private final InvoiceRepository invoices;
  private final InvoiceItemRepository items;
  private final InvoiceBalanceRepository balances;
  private final PaymentAllocationRepository allocations;
  private final PaymentRepository payments;

  InvoiceDetailsService(
      InvoiceRepository invoices,
      InvoiceItemRepository items,
      InvoiceBalanceRepository balances,
      PaymentAllocationRepository allocations,
      PaymentRepository payments) {
    this.invoices = invoices;
    this.items = items;
    this.balances = balances;
    this.allocations = allocations;
    this.payments = payments;
  }

  /** All from one moment, or a payment saved meanwhile would be in the list and not in the sum. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  InvoiceDetails read(Long id, CurrentUser user) {
    Invoice invoice = invoices.findById(id).orElseThrow(InvoiceDetailsService::notFound);
    // The view leaves out a voided invoice
    Optional<InvoiceBalance> balance = balances.findByInvoiceId(id);
    List<InvoiceItem> sold = items.findWithCategoryByInvoiceId(id);
    boolean seesCategories = user.can(Permission.PRODUCTS_VIEW);
    return new InvoiceDetails(
        id,
        invoice.getInvoiceNo(),
        invoice.getType(),
        balance
            .map(b -> InvoiceStatus.of(b.getTotalAmount(), b.getRemaining()))
            .orElse(InvoiceStatus.VOIDED),
        invoice.getCustomer().getId(),
        invoice.getCustomer().getFullName(),
        invoice.getInvoiceDate(),
        invoice.getDueDate(),
        invoice.getNotes(),
        invoice.getTotalAmount(),
        balance.map(InvoiceBalance::getPaid).orElse(null),
        balance.map(InvoiceBalance::getRemaining).orElse(null),
        discountTotal(sold),
        sold.stream().map(item -> describe(item, seesCategories)).toList(),
        user.can(Permission.PAYMENTS_VIEW) ? receipts(invoice) : null,
        user.can(Permission.PAYMENTS_VIEW) ? voidedReceipts(invoice) : null,
        balance.isPresent() ? null : voided(invoice),
        Optional.ofNullable(invoice.getReplaces()).map(Reference::to).orElse(null));
  }

  static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, "INVOICE_NOT_FOUND", "الفاتورة غير موجودة.");
  }

  private static InvoiceDetails.Item describe(InvoiceItem item, boolean withCategory) {
    return new InvoiceDetails.Item(
        item.getId(),
        item.getProduct().getId(),
        item.getDescription(),
        withCategory ? item.getProduct().getCategory().getName() : null,
        item.getQuantity(),
        item.getUnitPrice(),
        item.getListPrice(),
        discount(item),
        item.getLineTotal());
  }

  /** BR-20, from the prices stored with the item. Null if there is none. */
  private static BigDecimal discount(InvoiceItem item) {
    BigDecimal original = item.getListPrice();
    return original != null && item.getUnitPrice().compareTo(original) < 0
        ? original.subtract(item.getUnitPrice())
        : null;
  }

  private static BigDecimal discountTotal(List<InvoiceItem> items) {
    return items.stream()
        .filter(item -> discount(item) != null)
        .map(item -> discount(item).multiply(BigDecimal.valueOf(item.getQuantity())))
        .reduce(BigDecimal::add)
        .orElse(null);
  }

  /** The payments that count, oldest first. */
  List<InvoiceDetails.Receipt> receipts(Invoice invoice) {
    List<InvoiceDetails.Receipt> receipts = new ArrayList<>();
    BigDecimal remaining = invoice.getTotalAmount();
    for (PaymentAllocation allocation : allocations.findActiveByInvoiceId(invoice.getId())) {
      var payment = allocation.getPayment();
      remaining = remaining.subtract(allocation.getAmount());
      receipts.add(
          new InvoiceDetails.Receipt(
              payment.getId(),
              payment.getReceiptNo(),
              payment.getPaidAt(),
              payment.getMethod(),
              allocation.getAmount(),
              remaining,
              // One transaction saves both with one moment, and no later payment has it
              Objects.equals(payment.getCreatedAt(), invoice.getCreatedAt()),
              Optional.ofNullable(payment.getReplaces()).map(Payment::getReceiptNo).orElse(null)));
    }
    return receipts;
  }

  private List<InvoiceDetails.VoidedReceipt> voidedReceipts(Invoice invoice) {
    return allocations.findVoidedByInvoiceId(invoice.getId()).stream()
        .map(allocation -> {
          Payment payment = allocation.getPayment();
          return new InvoiceDetails.VoidedReceipt(
              payment.getId(),
              payment.getReceiptNo(),
              payment.getPaidAt(),
              payment.getMethod(),
              allocation.getAmount(),
              payment.getVoidReason(),
              payments.findByReplacesId(payment.getId()).map(Payment::getReceiptNo).orElse(null));
        })
        .toList();
  }

  private InvoiceDetails.Voided voided(Invoice invoice) {
    return new InvoiceDetails.Voided(
        invoice.getVoidedAt(),
        invoice.getVoidedBy().getFullName(),
        invoice.getVoidReason(),
        invoices.findByReplacesId(invoice.getId()).map(Reference::to).orElse(null));
  }
}

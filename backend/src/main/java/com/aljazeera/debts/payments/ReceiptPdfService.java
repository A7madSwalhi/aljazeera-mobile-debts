package com.aljazeera.debts.payments;

import static com.aljazeera.debts.pdf.TextLine.isolated;
import static com.aljazeera.debts.printing.PrintedWords.DAY;
import static com.aljazeera.debts.printing.PrintedWords.method;
import static com.aljazeera.debts.printing.PrintedWords.money;
import static com.aljazeera.debts.printing.PrintedWords.receipt;

import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.printing.Sheet;
import com.aljazeera.debts.printing.Sheet.Column;
import com.aljazeera.debts.printing.Sheet.Section;
import com.aljazeera.debts.printing.Sheet.Style;
import com.aljazeera.debts.printing.Sheet.Table;
import com.aljazeera.debts.printing.Sheet.Total;
import com.aljazeera.debts.printing.SheetPrinter;
import com.aljazeera.debts.printing.SheetPrinter.PrintedFile;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * The receipt for the customer (FR-15), from the same answer as the pages. Nothing is added up
 * here.
 */
@Service
class ReceiptPdfService {

  private final PaymentService payments;
  private final SheetPrinter printer;

  ReceiptPdfService(PaymentService payments, SheetPrinter printer) {
    this.payments = payments;
    this.printer = printer;
  }

  PrintedFile print(Long id, CurrentUser reader) {
    return printer.print(reader, () -> sheet(payments.read(reader, id)));
  }

  private static Sheet sheet(PaymentReceipt payment) {
    // On paper it could be taken for one that counts
    if (payment.voided() != null) {
      throw new ApiException(
          HttpStatus.CONFLICT, "PAYMENT_ALREADY_VOIDED", "هذه الدفعة ملغاة، فلا يُطبع إيصالها.");
    }
    String title = "إيصال";
    String number = receipt(payment.receiptNo());
    String subtitle = "الزبون: " + isolated(TypedText.clean(payment.customerName()));
    // The customer may still have the paper of the wrong one
    if (payment.replaces() != null) {
      subtitle += "، بدل الإيصال الملغى " + receipt(payment.replaces().receiptNo());
    }
    List<Total> totals = new ArrayList<>();
    totals.add(new Total("المبلغ المدفوع (د.أ)", money(payment.amount())));
    totals.add(new Total("طريقة الدفع", method(payment.method())));
    // Null for a reader who does not see it on the pages either
    boolean hasBalance = payment.customerBalance() != null;
    if (hasBalance) {
      totals.add(new Total("المتبقي على الزبون (د.أ)", money(payment.customerBalance())));
    }
    Table invoices =
        new Table(
            List.of(
                new Column("دُفعت على", 110.5f, Style.BOLD_TEXT),
                new Column("القيمة (د.أ)", 70f, Style.NUMBER)),
            payment.allocations().stream()
                .map(part ->
                    List.of(
                        (part.type() == InvoiceType.SALE ? "فاتورة " : "دين قديم ")
                            + part.invoiceNo(),
                        money(part.amount())))
                .toList(),
            List.of("المجموع", money(payment.amount())),
            "");
    return new Sheet(
        title + " " + number,
        title,
        number,
        "تاريخ الدفع " + DAY.format(payment.paidAt()),
        subtitle,
        totals,
        List.of(new Section(null, List.of(invoices))),
        hasBalance ? "المتبقي على الزبون من كل فواتيره وديونه، حتى وقت الإصدار." : "");
  }
}

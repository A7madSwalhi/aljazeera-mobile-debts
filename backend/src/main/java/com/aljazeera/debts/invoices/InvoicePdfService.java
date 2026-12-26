package com.aljazeera.debts.invoices;

import static com.aljazeera.debts.pdf.TextLine.isolated;
import static com.aljazeera.debts.printing.PrintedWords.DAY;
import static com.aljazeera.debts.printing.PrintedWords.money;

import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.invoices.InvoiceDetails.Item;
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
 * The invoice for the customer (FR-15). Every number is the one of its page, and nothing is added
 * up here. What is only for the shop stays out: the notes, the phone and the payments.
 */
@Service
class InvoicePdfService {

  private final InvoiceDetailsService details;
  private final SheetPrinter printer;

  InvoicePdfService(InvoiceDetailsService details, SheetPrinter printer) {
    this.details = details;
    this.printer = printer;
  }

  PrintedFile print(Long id, CurrentUser reader) {
    return printer.print(reader, () -> sheet(details.read(id, reader)));
  }

  private static Sheet sheet(InvoiceDetails invoice) {
    boolean isSale = invoice.type() == InvoiceType.SALE;
    // On paper it could be taken for one that counts
    if (invoice.voided() != null) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "INVOICE_ALREADY_VOIDED",
          isSale
              ? "هذه الفاتورة ملغاة، فلا تُطبع للزبون."
              : "هذا الدين القديم ملغى، فلا يُطبع للزبون.");
    }
    String title = isSale ? "فاتورة" : "دين قديم";
    String number = String.valueOf(invoice.invoiceNo());
    return new Sheet(
        title + " " + number,
        title,
        number,
        (isSale ? "تاريخ الفاتورة " : "تاريخ الدين ") + DAY.format(invoice.invoiceDate()),
        subtitle(invoice),
        totals(invoice),
        List.of(new Section(null, List.of(items(invoice)))),
        (isSale ? "المدفوع والمتبقي على هذه الفاتورة" : "المدفوع والمتبقي على هذا الدين")
            + " حتى وقت الإصدار.");
  }

  private static String subtitle(InvoiceDetails invoice) {
    String words = "الزبون: " + isolated(TypedText.clean(invoice.customerName()));
    if (invoice.dueDate() != null) {
      words += "، تاريخ الاستحقاق " + DAY.format(invoice.dueDate());
    }
    // The customer may still have the paper of the wrong one
    if (invoice.replaces() != null) {
      words += "، بدل الفاتورة الملغاة " + invoice.replaces().invoiceNo();
    }
    return words;
  }

  private static List<Total> totals(InvoiceDetails invoice) {
    List<Total> totals = new ArrayList<>();
    if (invoice.discountTotal() == null) {
      totals.add(new Total("المجموع (د.أ)", money(invoice.totalAmount())));
    } else {
      totals.add(new Total("المجموع بعد الخصم (د.أ)", money(invoice.totalAmount())));
      totals.add(new Total("الخصم", money(invoice.discountTotal())));
    }
    totals.add(new Total("المدفوع", money(invoice.paid())));
    totals.add(new Total("المتبقي", money(invoice.remaining())));
    return totals;
  }

  /** The original prices only when there is a discount, as on the page (BR-20). */
  private static Table items(InvoiceDetails invoice) {
    boolean hasDiscount = invoice.discountTotal() != null;
    List<Column> columns = new ArrayList<>();
    columns.add(new Column("السلعة", hasDiscount ? 63.5f : 83f, Style.BOLD_TEXT));
    columns.add(new Column("الكمية", hasDiscount ? 21f : 25.4f, Style.NUMBER));
    if (hasDiscount) {
      columns.add(new Column("السعر الأصلي", 32f, Style.NUMBER));
    }
    columns.add(new Column("السعر (د.أ)", hasDiscount ? 31f : 36.1f, Style.NUMBER));
    columns.add(new Column("المجموع (د.أ)", hasDiscount ? 33f : 36f, Style.NUMBER));

    List<String> sums = new ArrayList<>(List.of("المجموع"));
    while (sums.size() < columns.size() - 1) {
      sums.add("");
    }
    sums.add(money(invoice.totalAmount()));
    return new Table(
        columns,
        invoice.items().stream().map(item -> row(item, hasDiscount)).toList(),
        sums,
        "دين سابق من دفتر المحل، دون تفصيل سلع.");
  }

  private static List<String> row(Item item, boolean hasDiscount) {
    List<String> row = new ArrayList<>();
    row.add(isolated(TypedText.clean(item.description())));
    row.add(String.valueOf(item.quantity()));
    if (hasDiscount) {
      row.add(item.discount() == null ? "" : money(item.listPrice()));
    }
    row.add(money(item.unitPrice()));
    row.add(money(item.lineTotal()));
    return row;
  }
}

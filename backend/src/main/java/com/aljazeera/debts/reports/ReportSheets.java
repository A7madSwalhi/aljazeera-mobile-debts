package com.aljazeera.debts.reports;

import static com.aljazeera.debts.pdf.TextLine.isolated;
import static com.aljazeera.debts.pdf.TextLine.leftToRight;

import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.customers.CustomerChoice;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentMethod;
import com.aljazeera.debts.reports.Report.AgeingLine;
import com.aljazeera.debts.reports.Report.AgeingTotals;
import com.aljazeera.debts.reports.Report.CollectionTotals;
import com.aljazeera.debts.reports.Report.CustomerLine;
import com.aljazeera.debts.reports.Report.CustomerTotals;
import com.aljazeera.debts.reports.Report.InvoiceLine;
import com.aljazeera.debts.reports.Report.InvoiceTotals;
import com.aljazeera.debts.reports.Report.InvoiceWithDetails;
import com.aljazeera.debts.reports.Report.Item;
import com.aljazeera.debts.reports.Report.PaidPart;
import com.aljazeera.debts.reports.Report.PaymentLine;
import com.aljazeera.debts.reports.ReportSheet.Column;
import com.aljazeera.debts.reports.ReportSheet.Heading;
import com.aljazeera.debts.reports.ReportSheet.Section;
import com.aljazeera.debts.reports.ReportSheet.Style;
import com.aljazeera.debts.reports.ReportSheet.Table;
import com.aljazeera.debts.reports.ReportSheet.Total;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The words of the five reports as in design/pdf/report-samples.pdf. Every number is the one of
 * {@link ReportSearch}: nothing is added up here.
 */
final class ReportSheets {

  static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/uuuu");

  private static final String OF_INVOICES =
      "الفترة محسوبة على تاريخ الفاتورة، والمدفوع والمتبقي حتى يوم الإصدار.";
  private static final String SUM = "المجموع";

  private ReportSheets() {}

  static ReportSheet customers(Report<CustomerTotals, CustomerLine> report) {
    CustomerTotals totals = report.totals();
    return oneTable(
        report,
        "تقرير الزبائن",
        List.of(
            new Total("عدد الزبائن", String.valueOf(report.total())),
            new Total("مجموع الفواتير (د.أ)", money(totals.totalAmount())),
            new Total("المدفوع", money(totals.paid())),
            new Total("المتبقي", money(totals.remaining()))),
        List.of(
            new Column("الزبون", 38.1f, Style.BOLD_TEXT),
            new Column("الهاتف", 30.7f, Style.NUMBER),
            new Column("عدد الفواتير", 23.3f, Style.NUMBER),
            new Column("المجموع", 28.9f, Style.NUMBER),
            new Column("المدفوع", 28.8f, Style.NUMBER),
            new Column("المتبقي (د.أ)", 30.7f, Style.NUMBER)),
        report.items().stream()
            .map(line ->
                List.of(
                    customer(line.fullName(), line.late()),
                    leftToRight(TypedText.clean(line.phone())),
                    String.valueOf(line.invoiceCount()),
                    money(line.totalAmount()),
                    money(line.paid()),
                    money(line.remaining())))
            .toList(),
        List.of(
            SUM,
            "",
            String.valueOf(totals.invoiceCount()),
            money(totals.totalAmount()),
            money(totals.paid()),
            money(totals.remaining())),
        OF_INVOICES);
  }

  static ReportSheet invoices(Report<InvoiceTotals, InvoiceLine> report) {
    InvoiceTotals totals = report.totals();
    List<Total> boxes = invoiceCounts(report);
    boxes.add(new Total("المجموع (د.أ)", money(totals.totalAmount())));
    boxes.add(new Total("الخصم", money(totals.discount())));
    boxes.add(new Total("المتبقي", money(totals.remaining())));
    return oneTable(
        report,
        "تقرير الفواتير",
        boxes,
        List.of(
            new Column("الفاتورة", 21.7f, Style.BOLD_TEXT),
            new Column("التاريخ", 28.8f, Style.NUMBER),
            new Column("الزبون", 39.5f, Style.TEXT),
            new Column("الخصم", 21.8f, Style.NUMBER),
            new Column("المجموع", 23.4f, Style.NUMBER),
            new Column("المدفوع", 21.5f, Style.NUMBER),
            new Column("المتبقي", 23.8f, Style.NUMBER)),
        report.items().stream()
            .map(line ->
                List.of(
                    line.type() == InvoiceType.SALE
                        ? String.valueOf(line.invoiceNo())
                        : line.invoiceNo() + " دين قديم",
                    DAY.format(line.invoiceDate()),
                    isolated(TypedText.clean(line.customerName())),
                    money(line.discount()),
                    money(line.totalAmount()),
                    money(line.paid()),
                    money(line.remaining())))
            .toList(),
        List.of(
            SUM,
            "",
            "",
            money(totals.discount()),
            money(totals.totalAmount()),
            money(totals.paid()),
            money(totals.remaining())),
        OF_INVOICES);
  }

  static ReportSheet collection(Report<CollectionTotals, PaymentLine> report) {
    CollectionTotals totals = report.totals();
    List<Total> boxes = new ArrayList<>();
    boxes.add(new Total("مجموع التحصيل (د.أ)", money(totals.amount())));
    boxes.add(new Total("نقدًا", money(totals.cash())));
    boxes.add(new Total("كليك", money(totals.cliq())));
    // As on the page: without it the sum would not be clear
    if (totals.other().signum() != 0) {
      boxes.add(new Total("أخرى", money(totals.other())));
    }
    boxes.add(new Total("عدد الدفعات", String.valueOf(report.total())));
    return oneTable(
        report,
        "تقرير التحصيل",
        boxes,
        List.of(
            new Column("الإيصال", 28.9f, Style.BOLD_TEXT),
            new Column("التاريخ", 34.1f, Style.NUMBER),
            new Column("الزبون", 45.3f, Style.TEXT),
            new Column("الفاتورة", 21.4f, Style.TEXT),
            new Column("الطريقة", 21.8f, Style.TEXT),
            new Column("القيمة (د.أ)", 29f, Style.NUMBER)),
        report.items().stream()
            .map(line ->
                List.of(
                    receipt(line.receiptNo()),
                    DAY.format(line.paidAt()),
                    isolated(TypedText.clean(line.customerName())),
                    line.invoices().stream()
                        .map(invoice ->
                            invoice.type() == InvoiceType.SALE
                                ? String.valueOf(invoice.invoiceNo())
                                : invoice.invoiceNo() + " دين قديم")
                        .collect(Collectors.joining("، ")),
                    method(line.method()),
                    money(line.amount())))
            .toList(),
        List.of(SUM, "", "", "", "", money(totals.amount())),
        "الفترة محسوبة على تاريخ الدفع. لا يشمل الدفعات الملغاة.");
  }

  /**
   * @param today the day that the ages are counted to
   */
  static ReportSheet ageing(Report<AgeingTotals, AgeingLine> report, LocalDate today) {
    AgeingTotals totals = report.totals();
    ReportSheet sheet =
        oneTable(
            report,
            "تقرير أعمار الديون",
            List.of(
                new Total("مجموع الديون (د.أ)", money(totals.remaining())),
                new Total("حتى 30 يومًا", money(totals.upTo30())),
                new Total("31 إلى 60 يومًا", money(totals.from31To60())),
                new Total("أكثر من 60 يومًا", money(totals.over60()))),
            List.of(
                new Column("الزبون", 39.8f, Style.BOLD_TEXT),
                new Column("الهاتف", 30.7f, Style.NUMBER),
                new Column("حتى 30 يومًا", 25.1f, Style.NUMBER),
                new Column("31 إلى 60", 25.2f, Style.NUMBER),
                new Column("أكثر من 60", 25.5f, Style.NUMBER),
                new Column("المجموع (د.أ)", 34.2f, Style.NUMBER)),
            report.items().stream()
                .map(line ->
                    List.of(
                        customer(line.fullName(), line.late()),
                        leftToRight(TypedText.clean(line.phone())),
                        money(line.upTo30()),
                        money(line.from31To60()),
                        money(line.over60()),
                        money(line.remaining())))
                .toList(),
            List.of(
                SUM,
                "",
                money(totals.upTo30()),
                money(totals.from31To60()),
                money(totals.over60()),
                money(totals.remaining())),
            "العمر محسوب من تاريخ الفاتورة، على المتبقي منها فقط.");
    // On paper "today" says nothing
    return new ReportSheet(
        sheet.fileName(),
        sheet.title(),
        "حتى تاريخ " + DAY.format(today),
        sheet.subtitle(),
        sheet.totals(),
        sheet.sections(),
        sheet.note());
  }

  /**
   * @param address of the customer, which may be null
   */
  static ReportSheet customerDetails(
      Report<InvoiceTotals, InvoiceWithDetails> report, String address) {
    InvoiceTotals totals = report.totals();
    List<Total> boxes = invoiceCounts(report);
    boxes.add(new Total("المجموع (د.أ)", money(totals.totalAmount())));
    boxes.add(new Total("المدفوع", money(totals.paid())));
    boxes.add(new Total("المتبقي", money(totals.remaining())));
    CustomerChoice customer = report.customer();
    String name = TypedText.clean(customer.fullName());
    String place = TypedText.clean(address);
    return new ReportSheet(
        "تفاصيل " + name,
        name,
        report.filters().getFirst(),
        "تفاصيل حساب الزبون، الهاتف "
            + leftToRight(TypedText.clean(customer.phone()))
            + (place.isEmpty() ? "" : "، " + isolated(place)),
        boxes,
        report.items().stream().map(ReportSheets::section).toList(),
        OF_INVOICES);
  }

  private static Section section(InvoiceWithDetails line) {
    InvoiceLine invoice = line.invoice();
    boolean isSale = invoice.type() == InvoiceType.SALE;
    List<Table> tables = new ArrayList<>();
    tables.add(
        new Table(
            List.of(
                new Column("السلعة", 83f, Style.BOLD_TEXT),
                new Column("الكمية", 25.4f, Style.NUMBER),
                new Column("السعر (د.أ)", 36.1f, Style.NUMBER),
                new Column("المجموع (د.أ)", 36f, Style.NUMBER)),
            line.items().stream().map(ReportSheets::item).toList(),
            List.of(),
            "دين قديم من الدفتر، بلا سلع."));
    // Null for a reader who may not see payments
    if (line.payments() != null) {
      tables.add(
          new Table(
              List.of(
                  new Column("الدفعة", 83f, Style.BOLD_TEXT),
                  new Column("الطريقة", 25.4f, Style.TEXT),
                  new Column("التاريخ", 36.1f, Style.NUMBER),
                  new Column("القيمة (د.أ)", 36f, Style.NUMBER)),
              line.payments().stream().map(ReportSheets::payment).toList(),
              List.of(),
              isSale ? "لا توجد دفعات على هذه الفاتورة." : "لا توجد دفعات على هذا الدين."));
    }
    return new Section(
        new Heading(
            (isSale ? "فاتورة " : "دين قديم ") + invoice.invoiceNo(),
            DAY.format(invoice.invoiceDate()),
            List.of(
                new Total("المجموع", money(invoice.totalAmount())),
                new Total("المدفوع", money(invoice.paid())),
                new Total("المتبقي", money(invoice.remaining())))),
        tables);
  }

  private static List<String> item(Item item) {
    return List.of(
        isolated(TypedText.clean(item.description())),
        String.valueOf(item.quantity()),
        money(item.unitPrice()),
        money(item.lineTotal()));
  }

  private static List<String> payment(PaidPart payment) {
    return List.of(
        receipt(payment.receiptNo()),
        method(payment.method()),
        DAY.format(payment.paidAt()),
        money(payment.amount()));
  }

  // ---- what the reports share

  private static ReportSheet oneTable(
      Report<?, ?> report,
      String title,
      List<Total> totals,
      List<Column> columns,
      List<List<String>> rows,
      List<String> sums,
      String note) {
    List<String> filters = report.filters().subList(1, report.filters().size());
    return new ReportSheet(
        title,
        title,
        report.filters().getFirst(),
        "الفلاتر: "
            + (filters.isEmpty()
                ? "كل الزبائن"
                : filters.stream()
                    .map(words -> isolated(TypedText.clean(words)))
                    .collect(Collectors.joining("، "))),
        totals,
        List.of(new Section(null, List.of(new Table(columns, rows, sums, "")))),
        note);
  }

  /** The old debts are not invoices (BR-25), but without them the lines are more than the count. */
  private static List<Total> invoiceCounts(Report<InvoiceTotals, ?> report) {
    long invoices = report.totals().invoiceCount();
    List<Total> counts = new ArrayList<>();
    counts.add(new Total("عدد الفواتير", String.valueOf(invoices)));
    if (report.total() > invoices) {
      counts.add(new Total("ديون قديمة", String.valueOf(report.total() - invoices)));
    }
    return counts;
  }

  private static String customer(String fullName, boolean late) {
    return isolated(TypedText.clean(fullName)) + (late ? " (متأخر)" : "");
  }

  private static String receipt(Long receiptNo) {
    return "R-" + receiptNo;
  }

  private static String method(PaymentMethod method) {
    return switch (method) {
      case CASH -> "نقدًا";
      case CLIQ -> "كليك";
      case OTHER -> "أخرى";
    };
  }

  /** As on the page, always with three decimals. */
  private static String money(BigDecimal amount) {
    return amount.setScale(3, RoundingMode.UNNECESSARY).toPlainString();
  }
}

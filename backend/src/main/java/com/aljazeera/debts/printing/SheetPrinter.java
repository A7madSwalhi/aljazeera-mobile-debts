package com.aljazeera.debts.printing;

import static com.aljazeera.debts.pdf.TextLine.isolated;
import static com.aljazeera.debts.pdf.TextLine.leftToRight;

import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.printing.SheetWriter.Letterhead;
import com.aljazeera.debts.settings.Settings;
import com.aljazeera.debts.settings.SettingsRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

/**
 * Makes the PDF of a sheet, with the shop on top and who made it at the bottom. One file at a time
 * in the whole system. The file is only in memory and in the answer.
 */
@Service
public class SheetPrinter {

  private static final DateTimeFormatter MOMENT =
      DateTimeFormatter.ofPattern("dd/MM/uuuu الساعة HH:mm");

  /** A long one needs most of the memory that is free, so the others wait for it. */
  private final Semaphore turn = new Semaphore(1, true);

  private final SettingsRepository settings;
  private final Clock clock;
  private final Duration patience;

  public record PrintedFile(String name, byte[] content) {

    public ResponseEntity<byte[]> toResponse() {
      ContentDisposition disposition =
          ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build();
      return ResponseEntity.ok()
          .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
          .contentType(MediaType.APPLICATION_PDF)
          .body(content);
    }
  }

  @Autowired
  SheetPrinter(SettingsRepository settings, Clock clock) {
    this(settings, clock, Duration.ofSeconds(20));
  }

  /** For the tests. */
  SheetPrinter(SettingsRepository settings, Clock clock, Duration patience) {
    this.settings = settings;
    this.clock = clock;
    this.patience = patience;
  }

  /**
   * @param read runs when it is its turn, so the amounts are those of the moment on the paper
   */
  public PrintedFile print(CurrentUser reader, Supplier<Sheet> read) {
    waitForTurn();
    try {
      Sheet sheet = read.get();
      LocalDateTime now = LocalDateTime.now(clock);
      return new PrintedFile(
          PdfFileName.of(sheet.fileName(), now.toLocalDate()),
          SheetWriter.write(sheet, letterhead(reader, now)));
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    } finally {
      turn.release();
    }
  }

  private void waitForTurn() {
    try {
      if (turn.tryAcquire(patience.toMillis(), TimeUnit.MILLISECONDS)) {
        return;
      }
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
    }
    throw new ApiException(
        HttpStatus.SERVICE_UNAVAILABLE,
        "PDF_BUSY",
        "النظام يجهّز ملفًا آخر الآن. انتظر قليلًا ثم حاول مرة أخرى.");
  }

  private Letterhead letterhead(CurrentUser reader, LocalDateTime now) {
    Settings shop = settings.current();
    List<String> details = new ArrayList<>();
    details.add(TypedText.clean(shop.getShopName()));
    String phone = TypedText.clean(shop.getShopPhone());
    if (!phone.isEmpty()) {
      details.add("هاتف المحل: " + leftToRight(phone));
    }
    String address = TypedText.clean(shop.getShopAddress());
    if (!address.isEmpty()) {
      details.add("العنوان: " + isolated(address));
    }
    return new Letterhead(
        details,
        "أصدره: " + isolated(TypedText.clean(reader.fullName())) + "، " + MOMENT.format(now));
  }
}

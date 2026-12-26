package com.aljazeera.debts.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aljazeera.debts.common.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ReportPdfServiceTest {

  private final AllowedReports reports = mock(AllowedReports.class);
  private final ReportPdfService pdfs =
      new ReportPdfService(reports, null, null, Clock.systemUTC(), Duration.ofMillis(50));

  /** Two at once could need more memory than the server has. */
  @Test
  void oneFileAtATime() throws Exception {
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    when(reports.customers(any(), any(), any()))
        .thenAnswer(call -> {
          started.countDown();
          finish.await(10, TimeUnit.SECONDS);
          throw new IllegalStateException("the first one failed");
        });
    CompletableFuture<Void> first = CompletableFuture.runAsync(() -> pdfs.customers(null, null));
    assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
    assertThatThrownBy(() -> pdfs.invoices(null, null))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("النظام يجهّز ملفًا آخر الآن");

    finish.countDown();
    assertThat(first).failsWithin(Duration.ofSeconds(10));
    // Its turn is free again, although it failed
    when(reports.invoices(any(), any(), any())).thenThrow(new IllegalStateException("its turn"));
    assertThatThrownBy(() -> pdfs.invoices(null, null)).hasMessage("its turn");
  }
}

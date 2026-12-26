package com.aljazeera.debts.printing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.common.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class SheetPrinterTest {

  private final SheetPrinter printer =
      new SheetPrinter(null, Clock.systemUTC(), Duration.ofMillis(50));

  /** Two at once could need more memory than the server has. */
  @Test
  void oneFileAtATime() throws Exception {
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    CompletableFuture<Void> first =
        CompletableFuture.runAsync(() ->
            printer.print(
                null,
                () -> {
                  started.countDown();
                  await(finish);
                  throw new IllegalStateException("the first one failed");
                }));
    assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
    assertThatThrownBy(() -> print("not its turn"))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("النظام يجهّز ملفًا آخر الآن");

    finish.countDown();
    assertThat(first).failsWithin(Duration.ofSeconds(10));
    // Its turn is free again, although it failed
    assertThatThrownBy(() -> print("its turn")).hasMessage("its turn");
  }

  private void print(String failure) {
    printer.print(
        null,
        () -> {
          throw new IllegalStateException(failure);
        });
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
    }
  }
}

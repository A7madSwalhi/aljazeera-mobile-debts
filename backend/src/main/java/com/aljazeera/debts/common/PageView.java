package com.aljazeera.debts.common;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/** One page of a list, as docs/03-system-design/api.md describes it. */
public record PageView<T>(List<T> items, int page, int size, long total) {

  private static final int MAX_SIZE = 100;

  /** Far beyond any list here, and its first row still fits in an int. */
  private static final int MAX_PAGE = 1_000_000;

  /** A number outside the limits becomes the nearest allowed one. */
  public static Pageable request(int page, int size) {
    return PageRequest.of(Math.clamp(page, 0, MAX_PAGE), Math.clamp(size, 1, MAX_SIZE));
  }

  public static <T> PageView<T> of(Page<T> page) {
    return new PageView<>(
        page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements());
  }
}

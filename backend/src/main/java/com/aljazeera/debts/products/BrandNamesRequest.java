package com.aljazeera.debts.products;

import java.util.List;
import java.util.Objects;

/** The brands whose names were changed. They are saved together or not at all. */
record BrandNamesRequest(List<Change> brands) {

  /** Only a broken client sends none, so the answer is MALFORMED_REQUEST and not a field. */
  BrandNamesRequest {
    brands = List.copyOf(brands);
  }

  /**
   * @param names as typed, with a comma between them. Empty takes them all away
   * @param version of the names that the user saw, to notice a change made since
   */
  record Change(String brand, String names, Integer version) {

    Change {
      Objects.requireNonNull(brand, "brand");
      Objects.requireNonNull(version, "version");
    }
  }
}

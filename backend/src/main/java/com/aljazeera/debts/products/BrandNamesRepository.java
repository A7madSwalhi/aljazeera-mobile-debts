package com.aljazeera.debts.products;

import com.aljazeera.debts.common.BaseRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface BrandNamesRepository extends BaseRepository<BrandNames, Long> {

  /**
   * Every brand of a product, and after them those that only have names. "samsung" and "Samsung"
   * are one brand, called as most of its products call it. Version 0 has no row yet.
   */
  @Query(
      value =
          """
          SELECT coalesce(p.brand, b.brand) AS brand, coalesce(b.names, '') AS names,
                 coalesce(b.version, 0) AS version, p.brand IS NOT NULL AS used
          FROM (SELECT lower(brand) AS id, mode() WITHIN GROUP (ORDER BY brand) AS brand
                FROM products WHERE brand IS NOT NULL GROUP BY lower(brand)) p
          FULL JOIN brand_names b ON lower(b.brand) = p.id
          WHERE p.id IS NOT NULL OR b.names <> ''
          ORDER BY p.id IS NULL, lower(coalesce(p.brand, b.brand))
          """,
      nativeQuery = true)
  List<Line> findLines();

  /** Whatever the case of its letters. */
  @Query(value = "SELECT * FROM brand_names WHERE lower(brand) = lower(:brand)", nativeQuery = true)
  Optional<BrandNames> findByBrand(String brand);

  @Query(
      value = "SELECT EXISTS (SELECT 1 FROM products WHERE lower(brand) = lower(:brand))",
      nativeQuery = true)
  boolean isUsed(String brand);

  /** One change at a time, also of a brand that has no row to lock. Searching goes on. */
  @Modifying
  @Query(value = "LOCK TABLE brand_names IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
  void lockTable();

  /** A line of {@link #findLines}. */
  interface Line {
    String getBrand();

    String getNames();

    int getVersion();

    boolean getUsed();
  }
}

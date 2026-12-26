package com.aljazeera.debts.products;

import com.aljazeera.debts.common.BaseRepository;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ProductRepository extends BaseRepository<Product, Long> {

  /** With their categories in the same query. */
  @EntityGraph(attributePaths = "category")
  Page<Product> findAll(Specification<Product> filter, Pageable page);

  @Query("select distinct p.brand from Product p where p.brand is not null order by p.brand")
  List<String> findBrands();

  /** To show them. {@link #findAllByIdForShare} is for selling them. */
  List<Product> findByIdIn(List<Long> ids);

  boolean existsByNameAndIdNot(String name, Long id);

  boolean existsByBarcodeAndIdNot(String barcode, Long id);

  /**
   * Until the transaction ends, nobody changes these products, their price or their status. For
   * selling them: other sales go on. The order of the numbers keeps two of them from waiting for
   * each other.
   */
  @Query(
      value = "SELECT * FROM products WHERE id IN (:ids) ORDER BY id FOR SHARE",
      nativeQuery = true)
  List<Product> findAllByIdForShare(List<Long> ids);

  /**
   * One change of the products at a time, so that a name or a barcode stays free after it was
   * checked. Reading them and selling them are still possible.
   */
  @Modifying
  @Query(value = "LOCK TABLE products IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
  void lockTable();
}

package com.aljazeera.debts.products;

import com.aljazeera.debts.products.CategoryController.CategoryView;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CategoryRepository extends JpaRepository<Category, Long> {

  /** Every category with the number of its products, active or not, in one query. */
  @Query(
      """
      SELECT new com.aljazeera.debts.products.CategoryController$CategoryView(
        c.id, c.name, c.card, COUNT(p), c.updatedAt)
      FROM Category c LEFT JOIN Product p ON p.category = c
      GROUP BY c.id, c.name, c.card, c.updatedAt
      ORDER BY c.id
      """)
  List<CategoryView> findAllWithProductCount();

  @Query("SELECT COUNT(p) FROM Product p WHERE p.category.id = :id")
  long countProducts(Long id);

  /**
   * Until the transaction ends, no product can enter this category: its foreign key waits. Native,
   * because the PESSIMISTIC_WRITE of Hibernate is FOR NO KEY UPDATE, which lets the product in.
   */
  @Query(value = "SELECT * FROM categories WHERE id = :id FOR UPDATE", nativeQuery = true)
  Optional<Category> findByIdForUpdate(Long id);

  /**
   * Until the transaction ends, nobody deletes this category or changes it. For adding a product to
   * it: read the card option only after this.
   */
  @Query(value = "SELECT * FROM categories WHERE id = :id FOR SHARE", nativeQuery = true)
  Optional<Category> findByIdForShare(Long id);

  /**
   * One change of the categories at a time, so that two swapped names do not wait for each other.
   * Reading them and adding products are still possible.
   */
  @Modifying
  @Query(value = "LOCK TABLE categories IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
  void lockTable();
}

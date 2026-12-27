package com.aljazeera.debts.customers;

import com.aljazeera.debts.common.BaseRepository;
import com.aljazeera.debts.common.TypedText;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CustomerRepository extends BaseRepository<Customer, Long> {

  /** Not LIKE, so that % and _ mean themselves. */
  String MATCHES =
      """
      where (:active is null or c.active = :active) and (locate(:name,
          lower(function('translate', c.fullName, '\
      """
          + TypedText.SEARCH_FROM
          + "', '"
          + TypedText.SEARCH_TO
          + """
              '))) > 0
            or locate(:phone, c.phone) > 0)
          """;

  String OWES =
      """
      and exists (select b.invoiceId from InvoiceBalance b
        where b.customerId = c.id and b.remaining > 0)
      """;

  /**
   * The customers with the number of their invoices and what they owe, the largest debt first. The
   * view leaves out voided invoices. An opening balance is a debt but not an invoice (BR-25).
   *
   * @param name part of the name, from {@link TypedText#toSearchText}
   * @param phone part of the phone, without spaces
   * @param active null for both
   */
  @Query(
      value =
          """
          select new com.aljazeera.debts.customers.CustomerView(
            c.id, c.fullName, c.phone, c.address, c.active,
            count(b.invoiceId) filter (where b.type = SALE),
            coalesce(sum(b.remaining), 0), c.updatedAt)
          from Customer c left join InvoiceBalance b on b.customerId = c.id
          """
              + MATCHES
              + """
              group by c.id, c.fullName, c.phone, c.address, c.active, c.updatedAt
              order by coalesce(sum(b.remaining), 0) desc, c.fullName, c.id
              """,
      countQuery = "select count(c) from Customer c " + MATCHES)
  Page<CustomerView> search(String name, String phone, Boolean active, Pageable page);

  /**
   * The same search over the active customers, for an invoice. By name and not by debt, because
   * even the order would tell who owes more to a user who may not see it.
   */
  @Query(
      value =
          "select new com.aljazeera.debts.customers.CustomerChoice(c.id, c.fullName, c.phone)"
              + " from Customer c "
              + MATCHES
              + " order by c.fullName, c.id",
      countQuery = "select count(c) from Customer c " + MATCHES)
  Page<CustomerChoice> searchChoices(String name, String phone, Boolean active, Pageable page);

  /**
   * The same search over the customers who owe, for a payment. A stopped one may owe an old debt.
   */
  @Query(
      value =
          "select new com.aljazeera.debts.customers.CustomerChoice(c.id, c.fullName, c.phone)"
              + " from Customer c "
              + MATCHES
              + OWES
              + " order by c.fullName, c.id",
      countQuery = "select count(c) from Customer c " + MATCHES + OWES)
  Page<CustomerChoice> searchOwing(String name, String phone, Boolean active, Pageable page);

  List<Customer> findByIdIn(List<Long> ids);

  /** The first other customer with this phone. */
  Optional<Customer> findFirstByPhoneAndIdNotOrderById(String phone, Long id);

  /**
   * The first step of everything that changes the balance or the status of a customer. Until the
   * transaction ends, everyone else who asks the same way waits, and so does a new invoice or
   * payment, because of its foreign key. Native, because the PESSIMISTIC_WRITE of Hibernate is FOR
   * NO KEY UPDATE, which lets the invoice in.
   */
  @Query(value = "SELECT * FROM customers WHERE id = :id FOR UPDATE", nativeQuery = true)
  Optional<Customer> findByIdForUpdate(Long id);

  /**
   * Until the transaction ends, nobody else can add or change a customer, or take this lock.
   * Reading and locking a row are still possible. For a decision that depends on all the customers.
   */
  @Modifying
  @Query(value = "LOCK TABLE customers IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
  void lockTable();
}

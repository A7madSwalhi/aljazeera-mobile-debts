package com.aljazeera.debts.invoices;

import com.aljazeera.debts.products.Product;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import org.hibernate.annotations.Immutable;

/** A sold product, with its description and prices as they were at the time of sale (BR-02). */
@Entity
@Immutable
@Table(name = "invoice_items")
public class InvoiceItem {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "invoice_id", nullable = false)
  private Invoice invoice;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "product_id", nullable = false)
  private Product product;

  @Column(name = "description", length = 200, nullable = false)
  private String description;

  @Column(name = "serial_no", length = 50)
  private String serialNo;

  @Column(name = "quantity", nullable = false)
  private int quantity;

  @Column(name = "unit_price", precision = 12, scale = 3, nullable = false)
  private BigDecimal unitPrice;

  @Column(name = "list_price", precision = 12, scale = 3)
  private BigDecimal listPrice;

  @Column(name = "line_total", precision = 12, scale = 3, nullable = false)
  private BigDecimal lineTotal;

  /** For JPA. */
  protected InvoiceItem() {}

  public InvoiceItem(
      Invoice invoice,
      Product product,
      String description,
      String serialNo,
      int quantity,
      BigDecimal unitPrice,
      BigDecimal listPrice) {
    this.invoice = invoice;
    this.product = product;
    this.description = description;
    this.serialNo = serialNo;
    this.quantity = quantity;
    this.unitPrice = unitPrice;
    this.listPrice = listPrice;
    this.lineTotal = unitPrice.multiply(BigDecimal.valueOf(quantity));
  }

  public Long getId() {
    return id;
  }

  public Invoice getInvoice() {
    return invoice;
  }

  public Product getProduct() {
    return product;
  }

  public String getDescription() {
    return description;
  }

  public String getSerialNo() {
    return serialNo;
  }

  public int getQuantity() {
    return quantity;
  }

  public BigDecimal getUnitPrice() {
    return unitPrice;
  }

  public BigDecimal getListPrice() {
    return listPrice;
  }

  public BigDecimal getLineTotal() {
    return lineTotal;
  }
}

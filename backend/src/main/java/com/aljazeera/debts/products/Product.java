package com.aljazeera.debts.products;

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
import java.time.Instant;

/** A product and its current default price. */
@Entity
@Table(name = "products")
public class Product {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "category_id", nullable = false)
  private Category category;

  @Column(name = "name", length = 200, nullable = false)
  private String name;

  @Column(name = "brand", length = 50)
  private String brand;

  @Column(name = "barcode", length = 50)
  private String barcode;

  @Column(name = "face_value", precision = 12, scale = 3)
  private BigDecimal faceValue;

  @Column(name = "default_price", precision = 12, scale = 3, nullable = false)
  private BigDecimal defaultPrice;

  @Column(name = "image_path", length = 255)
  private String imagePath;

  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  /** Of the fields of {@link #edit} only. The status and the photo have their own requests. */
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** For JPA. */
  protected Product() {}

  public Product(
      Category category,
      String name,
      String brand,
      String barcode,
      BigDecimal faceValue,
      BigDecimal defaultPrice,
      Instant createdAt) {
    this.category = category;
    this.name = name;
    this.brand = brand;
    this.barcode = barcode;
    this.faceValue = faceValue;
    this.defaultPrice = defaultPrice;
    this.createdAt = createdAt;
    this.updatedAt = createdAt;
  }

  void edit(
      Category category,
      String name,
      String brand,
      String barcode,
      BigDecimal faceValue,
      BigDecimal defaultPrice,
      Instant updatedAt) {
    this.category = category;
    this.name = name;
    this.brand = brand;
    this.barcode = barcode;
    this.faceValue = faceValue;
    this.defaultPrice = defaultPrice;
    this.updatedAt = updatedAt;
  }

  void setActive(boolean active) {
    this.active = active;
  }

  /** The file name from {@link ImageStore}, or null for no photo. */
  void setImagePath(String imagePath) {
    this.imagePath = imagePath;
  }

  public Long getId() {
    return id;
  }

  public Category getCategory() {
    return category;
  }

  public String getName() {
    return name;
  }

  public String getBrand() {
    return brand;
  }

  public String getBarcode() {
    return barcode;
  }

  public BigDecimal getFaceValue() {
    return faceValue;
  }

  public BigDecimal getDefaultPrice() {
    return defaultPrice;
  }

  public String getImagePath() {
    return imagePath;
  }

  public boolean isActive() {
    return active;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}

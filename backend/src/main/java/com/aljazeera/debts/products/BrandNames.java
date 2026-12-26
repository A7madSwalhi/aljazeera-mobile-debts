package com.aljazeera.debts.products;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The other names that find the products of a brand (FR-24). A brand is only a text in its
 * products, so a row stays when no product has the brand any more.
 */
@Entity
@Table(name = "brand_names")
public class BrandNames {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  /** Unique, whatever the case of its letters. */
  @Column(nullable = false, updatable = false, length = 50)
  private String brand;

  /** As {@link BrandNamesRules#join} writes them. Empty when there are none. */
  @Column(nullable = false, length = 518)
  private String names;

  @Column(nullable = false)
  private int version = 1;

  /** For JPA. */
  protected BrandNames() {}

  BrandNames(String brand, String names) {
    this.brand = brand;
    this.names = names;
  }

  void edit(String names) {
    this.names = names;
    version++;
  }

  public Long getId() {
    return id;
  }

  public String getNames() {
    return names;
  }

  /** Grows with every change, to notice a change made since. */
  public int getVersion() {
    return version;
  }
}

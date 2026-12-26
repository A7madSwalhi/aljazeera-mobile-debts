package com.aljazeera.debts.products;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A product category. Products in a card category need a face value (BR-24). */
@Entity
@Table(name = "categories")
public class Category {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "name", length = 100, nullable = false)
  private String name;

  @Column(name = "is_card", nullable = false)
  private boolean card;

  /** For JPA. */
  protected Category() {}

  public Category(String name, boolean card) {
    this.name = name;
    this.card = card;
  }

  void edit(String name, boolean card) {
    this.name = name;
    this.card = card;
  }

  public Long getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public boolean isCard() {
    return card;
  }
}

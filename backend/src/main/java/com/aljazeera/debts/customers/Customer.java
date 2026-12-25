package com.aljazeera.debts.customers;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * A customer. Deactivated, never deleted. The balance is computed, so it is not a field (BR-01).
 */
@Entity
@Table(name = "customers")
public class Customer {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "full_name", length = 100, nullable = false)
  private String fullName;

  @Column(name = "phone", length = 20, nullable = false)
  private String phone;

  @Column(name = "address", length = 200)
  private String address;

  @Column(name = "notes", length = 500)
  private String notes;

  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  /** For JPA. */
  protected Customer() {}

  public Customer(String fullName, String phone, String address, String notes, Instant createdAt) {
    this.fullName = fullName;
    this.phone = phone;
    this.address = address;
    this.notes = notes;
    this.createdAt = createdAt;
  }

  /** The notes have no field in the form yet, so an edit keeps them. */
  void edit(String fullName, String phone, String address) {
    this.fullName = fullName;
    this.phone = phone;
    this.address = address;
  }

  void setActive(boolean active) {
    this.active = active;
  }

  public Long getId() {
    return id;
  }

  public String getFullName() {
    return fullName;
  }

  public String getPhone() {
    return phone;
  }

  public String getAddress() {
    return address;
  }

  public String getNotes() {
    return notes;
  }

  public boolean isActive() {
    return active;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}

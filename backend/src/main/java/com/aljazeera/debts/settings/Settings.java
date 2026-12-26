package com.aljazeera.debts.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalTime;

/** The shop settings: one row, inserted by the first migration. */
@Entity
@Table(name = "settings")
public class Settings {

  @Id private Short id;

  @Column(name = "shop_name", length = 100, nullable = false)
  private String shopName;

  @Column(name = "shop_phone", length = 20)
  private String shopPhone;

  @Column(name = "shop_address", length = 200)
  private String shopAddress;

  @Column(name = "late_days", nullable = false)
  private int lateDays;

  @Column(name = "backup_time", nullable = false)
  private LocalTime backupTime;

  @Column(name = "backup_keep", nullable = false)
  private int backupKeep;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** For JPA. */
  protected Settings() {}

  void edit(
      String shopName,
      String shopPhone,
      String shopAddress,
      int lateDays,
      LocalTime backupTime,
      int backupKeep,
      Instant updatedAt) {
    this.shopName = shopName;
    this.shopPhone = shopPhone;
    this.shopAddress = shopAddress;
    this.lateDays = lateDays;
    this.backupTime = backupTime;
    this.backupKeep = backupKeep;
    this.updatedAt = updatedAt;
  }

  Short getId() {
    return id;
  }

  public String getShopName() {
    return shopName;
  }

  public String getShopPhone() {
    return shopPhone;
  }

  public String getShopAddress() {
    return shopAddress;
  }

  public int getLateDays() {
    return lateDays;
  }

  public LocalTime getBackupTime() {
    return backupTime;
  }

  /** How many days keep their automatic copies. The monthly ones are extra. */
  public int getBackupKeep() {
    return backupKeep;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}

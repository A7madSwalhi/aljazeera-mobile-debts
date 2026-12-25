package com.aljazeera.debts.users;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** What a CUSTOM user can do in one section. */
@Entity
@Table(name = "user_permissions")
public class UserPermission {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id", nullable = false, updatable = false)
  private User user;

  @Enumerated(EnumType.STRING)
  @Column(name = "resource", length = 30, nullable = false, updatable = false)
  private PermissionResource resource;

  @Column(name = "can_view", nullable = false)
  private boolean canView;

  @Column(name = "can_create", nullable = false)
  private boolean canCreate;

  @Column(name = "can_edit", nullable = false)
  private boolean canEdit;

  /** For JPA. */
  protected UserPermission() {}

  public UserPermission(
      User user, PermissionResource resource, boolean canView, boolean canCreate, boolean canEdit) {
    this.user = user;
    this.resource = resource;
    this.canView = canView;
    this.canCreate = canCreate;
    this.canEdit = canEdit;
  }

  public Long getId() {
    return id;
  }

  public User getUser() {
    return user;
  }

  public PermissionResource getResource() {
    return resource;
  }

  public boolean isCanView() {
    return canView;
  }

  public boolean isCanCreate() {
    return canCreate;
  }

  public boolean isCanEdit() {
    return canEdit;
  }
}

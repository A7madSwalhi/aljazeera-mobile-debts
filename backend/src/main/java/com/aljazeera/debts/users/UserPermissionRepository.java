package com.aljazeera.debts.users;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserPermissionRepository extends JpaRepository<UserPermission, Long> {

  List<UserPermission> findByUserId(Long userId);

  /** Runs at once, before the new rows of the same user are added. */
  @Modifying
  @Query("DELETE FROM UserPermission p WHERE p.user.id = :userId")
  void deleteByUserId(Long userId);
}

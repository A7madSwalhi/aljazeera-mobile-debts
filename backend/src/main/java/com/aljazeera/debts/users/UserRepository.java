package com.aljazeera.debts.users;

import com.aljazeera.debts.common.BaseRepository;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends BaseRepository<User, Long> {

  Optional<User> findByUsername(String username);

  /** Until the transaction ends, everyone else who asks for this user the same way waits. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT u FROM User u WHERE u.id = :id")
  Optional<User> findByIdForUpdate(Long id);

  List<User> findAllByOrderById();

  /** Fails here and not at the commit, for example when the username is taken. */
  User saveAndFlush(User user);

  long count();

  long countByActiveTrue();

  long countByRoleAndActiveTrue(Role role);

  /**
   * Until the transaction ends, nobody else can add or change a user, or take this lock. Reading is
   * still possible. For a decision that depends on all the users.
   */
  @Modifying
  @Query(value = "LOCK TABLE users IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
  void lockTable();
}

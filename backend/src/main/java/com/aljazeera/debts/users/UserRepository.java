package com.aljazeera.debts.users;

import com.aljazeera.debts.common.BaseRepository;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends BaseRepository<User, Long> {

  Optional<User> findByUsername(String username);

  long count();

  /**
   * Until the transaction ends, nobody else can add or change a user, or take this lock. Reading is
   * still possible. For a decision that depends on all the users.
   */
  @Modifying
  @Query(value = "LOCK TABLE users IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
  void lockTable();
}

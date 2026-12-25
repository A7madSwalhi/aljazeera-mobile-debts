package com.aljazeera.debts.users;

import com.aljazeera.debts.common.BaseRepository;
import java.util.Optional;

public interface UserRepository extends BaseRepository<User, Long> {

  Optional<User> findByUsername(String username);
}

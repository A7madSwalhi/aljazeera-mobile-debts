package com.aljazeera.debts.common;

import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;

/** A repository without delete: most rows here are deactivated or voided, never deleted (BR-05). */
@NoRepositoryBean
public interface BaseRepository<T, I> extends Repository<T, I> {

  <S extends T> S save(S entity);

  Optional<T> findById(I id);

  List<T> findAll();
}

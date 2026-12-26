package com.aljazeera.debts.backup;

import com.aljazeera.debts.common.BaseRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.Query;

public interface BackupRepository extends BaseRepository<Backup, Long> {

  boolean existsByStatus(BackupStatus status);

  List<Backup> findAllByStatusOrderByCreatedAtDescIdDesc(BackupStatus status);

  /** The newest first. Of the failures only the recent ones: they have no file. */
  @Query(
      """
      select b from Backup b where b.status <> FAILED or b.createdAt >= :failedSince
      order by b.createdAt desc, b.id desc
      """)
  List<Backup> findAllForList(Instant failedSince);

  /** The automatic ones of a time, both ends included, the newest first. */
  @Query(
      """
      select b from Backup b where b.kind = AUTO and b.createdAt between :from and :to
      order by b.createdAt desc, b.id desc
      """)
  List<Backup> findAutomatic(Instant from, Instant to);

  /**
   * Only for a row whose file is gone, or a failure that a newer one replaces. Unlike invoices and
   * payments, the row of a backup says nothing without its file.
   */
  void delete(Backup backup);
}

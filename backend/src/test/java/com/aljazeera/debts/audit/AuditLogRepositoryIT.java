package com.aljazeera.debts.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.common.AbstractRepositoryIT;
import com.aljazeera.debts.users.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class AuditLogRepositoryIT extends AbstractRepositoryIT {

  @Autowired private AuditLogRepository auditLogs;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void aLogIsReadBackWithItsJson() {
    User user = savedUser();
    Long id =
        auditLogs
            .save(
                new AuditLog(
                    user,
                    AuditAction.UPDATE,
                    AuditEntityType.PRODUCT,
                    7L,
                    "{\"defaultPrice\": \"5.000\"}",
                    "{\"defaultPrice\": \"4.500\"}",
                    NOW))
            .getId();
    flushAndClear();

    AuditLog log = auditLogs.findById(id).orElseThrow();

    assertThat(log.getId()).isEqualTo(id);
    assertThat(log.getUser().getId()).isEqualTo(user.getId());
    assertThat(log.getAction()).isEqualTo(AuditAction.UPDATE);
    assertThat(log.getEntityType()).isEqualTo(AuditEntityType.PRODUCT);
    assertThat(log.getEntityId()).isEqualTo(7L);
    assertThat(log.getOldValues()).isEqualTo("{\"defaultPrice\": \"5.000\"}");
    assertThat(log.getNewValues()).isEqualTo("{\"defaultPrice\": \"4.500\"}");
    assertThat(log.getCreatedAt()).isEqualTo(NOW);
    // a JSON object, not a quoted string
    assertThat(
            jdbc.queryForObject(
                "SELECT new_values ->> 'defaultPrice' FROM audit_logs WHERE id = ?",
                String.class,
                id))
        .isEqualTo("4.500");
  }

  /** BR-12 */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "UPDATE audit_logs SET action = 'X'",
        "DELETE FROM audit_logs",
        "TRUNCATE audit_logs"
      })
  void theDatabaseRejectsAnyChange(String sql) {
    auditLogs.save(
        new AuditLog(null, AuditAction.LOGIN_FAILED, AuditEntityType.USER, null, null, null, NOW));
    flushAndClear();

    assertThatThrownBy(() -> jdbc.update(sql)).hasMessageContaining("audit_logs is append-only");
  }
}

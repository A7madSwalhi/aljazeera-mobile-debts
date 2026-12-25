package com.aljazeera.debts.audit;

import com.aljazeera.debts.users.User;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * The only way to write the audit log. It runs inside the transaction of the change itself and
 * refuses to run without one, so both are saved or neither is (NFR-07). How to use it:
 * docs/03-system-design/audit.md.
 */
@Service
public class AuditService {

  // Its own mapper: the settings of the API must not change what is stored
  private static final JsonMapper JSON = new JsonMapper();

  private final AuditLogRepository auditLogs;
  private final EntityManager entityManager;
  private final Clock clock;

  AuditService(AuditLogRepository auditLogs, EntityManager entityManager, Clock clock) {
    this.auditLogs = auditLogs;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  /**
   * Records one operation. Pass the fields before and after it: only those that differ are stored,
   * and secrets never are. An UPDATE that changed nothing is not recorded.
   *
   * @param entityId null only when there is no row, such as a login with an unknown name
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void record(
      AuditActor actor,
      AuditAction action,
      AuditEntityType entityType,
      Long entityId,
      AuditValues before,
      AuditValues after) {
    AuditDiff diff = AuditDiff.between(before, after);
    if (action == AuditAction.UPDATE && !diff.changed()) {
      return;
    }
    User user =
        actor.userId() == null ? null : entityManager.getReference(User.class, actor.userId());
    auditLogs.save(
        new AuditLog(
            user,
            action,
            entityType,
            entityId,
            json(diff.oldValues()),
            json(diff.newValues()),
            clock.instant()));
  }

  private static String json(Map<String, Object> values) {
    return values == null ? null : JSON.writeValueAsString(values);
  }
}

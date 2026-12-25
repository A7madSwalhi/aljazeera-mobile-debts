package com.aljazeera.debts.audit;

import static com.aljazeera.debts.audit.AuditAction.*;
import static com.aljazeera.debts.audit.AuditEntityType.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.users.Role;
import com.aljazeera.debts.users.User;
import com.aljazeera.debts.users.UserRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

/** Real transactions on PostgreSQL. The test itself has none, so commits and rollbacks happen. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditServiceIT {

  private static final Instant NOW = Instant.parse("2026-12-25T21:30:00Z");
  private static final long NO_SUCH_USER = 999_999L;
  private static final AuditValues NONE = AuditValues.none();

  @TestBean private Clock clock;

  @Autowired private AuditService audit;
  @Autowired private TransactionTemplate tx;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private CustomerRepository customers;
  @Autowired private UserRepository users;

  private Long userId;

  static Clock clock() {
    return Clock.fixed(NOW, ClockConfiguration.ZONE);
  }

  @BeforeEach
  void saveUser() {
    // Logs cannot be deleted, so every test uses its own user
    String username = "u" + UUID.randomUUID().toString().substring(0, 20);
    userId = users.save(new User(username, "hash", "صاحب المحل", Role.ADMIN, NOW)).getId();
  }

  @Test
  void theChangeAndItsLogAreCommittedTogether() {
    Long customerId =
        tx.execute(status -> {
          Long id = customers.save(customer("محمد العلي")).getId();
          audit.record(
              AuditActor.user(userId),
              CREATE,
              CUSTOMER,
              id,
              NONE,
              AuditValues.of("fullName", "محمد العلي").with("address", null));
          return id;
        });

    Map<String, Object> log = onlyLog(CUSTOMER, customerId);
    assertThat(log)
        .containsEntry("user_id", userId)
        .containsEntry("action", "CREATE")
        .containsEntry("old_values", null)
        .containsEntry("new_values", "{\"fullName\": \"محمد العلي\"}");
    assertThat(log.get("created_at")).isEqualTo(Timestamp.from(NOW));
  }

  /** NFR-07: PostgreSQL itself refuses the log, because the user does not exist. */
  @Test
  void aFailedLogRollsTheChangeBack() {
    String name = uniqueName();

    assertThatThrownBy(() -> tx.executeWithoutResult(status -> saveWithFailingLog(name)))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(customersNamed(name)).isZero();
  }

  @Test
  void aCallerThatHidesTheFailureStillCannotCommit() {
    String name = uniqueName();

    assertThatThrownBy(() ->
            tx.executeWithoutResult(status -> {
              try {
                saveWithFailingLog(name);
              } catch (DataIntegrityViolationException hidden) {
                // the point of this test
              }
            }))
        .isInstanceOf(UnexpectedRollbackException.class);

    assertThat(customersNamed(name)).isZero();
  }

  @Test
  void aRefusedValueAlsoRollsTheChangeBack() {
    String name = uniqueName();

    assertThatThrownBy(() ->
            tx.executeWithoutResult(status -> {
              Long id = customers.save(customer(name)).getId();
              try {
                audit.record(
                    AuditActor.none(), CREATE, CUSTOMER, id, NONE, AuditValues.of("amount", 5.0d));
              } catch (IllegalArgumentException hidden) {
                // the point of this test
              }
            }))
        .isInstanceOf(UnexpectedRollbackException.class);

    assertThat(customersNamed(name)).isZero();
  }

  @Test
  void aRolledBackChangeLeavesNoLog() {
    long id = newEntityId();

    tx.executeWithoutResult(status -> {
      audit.record(AuditActor.user(userId), DEACTIVATE, CUSTOMER, id, NONE, NONE);
      status.setRollbackOnly();
    });

    assertThat(logs(CUSTOMER, id)).isEmpty();
  }

  @Test
  void itRefusesToRunWithoutATransaction() {
    long id = newEntityId();

    assertThatThrownBy(
            () -> audit.record(AuditActor.user(userId), DEACTIVATE, CUSTOMER, id, NONE, NONE))
        .isInstanceOf(IllegalTransactionStateException.class);

    assertThat(logs(CUSTOMER, id)).isEmpty();
  }

  @Test
  void anUpdateThatChangesNothingIsNotRecorded() {
    long id = newEntityId();

    record(
        AuditActor.user(userId),
        UPDATE,
        PRODUCT,
        id,
        AuditValues.of("defaultPrice", new BigDecimal("5")),
        AuditValues.of("defaultPrice", new BigDecimal("5.000")));

    assertThat(logs(PRODUCT, id)).isEmpty();
  }

  @Test
  void aPasswordNeverReachesTheTable() {
    String hash = "$2a$12$" + "x".repeat(53);

    record(
        AuditActor.user(userId),
        UPDATE,
        USER,
        userId,
        AuditValues.of("passwordHash", "s3cret-old").with("mustChangePassword", false),
        AuditValues.of("passwordHash", hash)
            .with("mustChangePassword", true)
            .with("request", Map.of("password", "s3cret-new", "items", List.of(hash))));

    Map<String, Object> log = onlyLog(USER, userId);
    assertThat(log)
        .containsEntry("old_values", "{\"request\": null, \"mustChangePassword\": false}")
        .containsEntry(
            "new_values", "{\"request\": {\"items\": []}, \"mustChangePassword\": true}");
  }

  @Test
  void eventsWithoutAUserAreRecorded() {
    String typedName = uniqueName();

    record(
        AuditActor.none(), LOGIN_FAILED, USER, null, NONE, AuditValues.of("username", typedName));

    assertThat(
            jdbc.queryForMap(
                "SELECT user_id, entity_id FROM audit_logs WHERE new_values ->> 'username' = ?",
                typedName))
        .containsEntry("user_id", null)
        .containsEntry("entity_id", null);
    assertThatThrownBy(() -> AuditActor.user(null)).isInstanceOf(IllegalArgumentException.class);
  }

  /** TC-17, without the operations themselves: each one is tested again in its own story. */
  @ParameterizedTest(name = "{0} {1}")
  @MethodSource
  void everyOperationInTheCoverageTableIsRecordedOnce(
      AuditAction action,
      AuditEntityType type,
      AuditValues before,
      AuditValues after,
      String oldValues,
      String newValues) {
    long id = newEntityId();

    record(AuditActor.user(userId), action, type, id, before, after);

    assertThat(onlyLog(type, id))
        .containsEntry("action", action.name())
        .containsEntry("old_values", oldValues)
        .containsEntry("new_values", newValues);
  }

  static Stream<Arguments> everyOperationInTheCoverageTableIsRecordedOnce() {
    AuditValues active = AuditValues.of("active", true);
    AuditValues inactive = AuditValues.of("active", false);
    String activeJson = "{\"active\": true}";
    String inactiveJson = "{\"active\": false}";
    return Stream.of(
        arguments(CREATE, CUSTOMER, NONE, name("أ"), null, "{\"name\": \"أ\"}"),
        arguments(UPDATE, CUSTOMER, name("أ"), name("ب"), "{\"name\": \"أ\"}", "{\"name\": \"ب\"}"),
        arguments(DEACTIVATE, CUSTOMER, active, inactive, activeJson, inactiveJson),
        arguments(ACTIVATE, CUSTOMER, inactive, active, inactiveJson, activeJson),
        arguments(CREATE, PRODUCT, NONE, name("أ"), null, "{\"name\": \"أ\"}"),
        arguments(
            UPDATE,
            PRODUCT,
            AuditValues.of("defaultPrice", new BigDecimal("23")),
            AuditValues.of("defaultPrice", new BigDecimal("25")),
            "{\"defaultPrice\": \"23.000\"}",
            "{\"defaultPrice\": \"25.000\"}"),
        arguments(
            UPDATE,
            PRODUCT,
            AuditValues.of("imagePath", null),
            AuditValues.of("imagePath", "a.jpg"),
            "{\"imagePath\": null}",
            "{\"imagePath\": \"a.jpg\"}"),
        arguments(DEACTIVATE, PRODUCT, active, inactive, activeJson, inactiveJson),
        arguments(ACTIVATE, PRODUCT, inactive, active, inactiveJson, activeJson),
        arguments(CREATE, CATEGORY, NONE, name("أ"), null, "{\"name\": \"أ\"}"),
        arguments(UPDATE, CATEGORY, name("أ"), name("ب"), "{\"name\": \"أ\"}", "{\"name\": \"ب\"}"),
        arguments(DELETE, CATEGORY, name("أ"), NONE, "{\"name\": \"أ\"}", null),
        // BR-18: the price of the product and the price of the sale
        arguments(
            CREATE,
            INVOICE,
            NONE,
            AuditValues.of(
                "items",
                List.of(
                    AuditValues.of("listPrice", new BigDecimal("25"))
                        .with("unitPrice", new BigDecimal("23")))),
            null,
            "{\"items\": [{\"listPrice\": \"25.000\", \"unitPrice\": \"23.000\"}]}"),
        arguments(
            VOID, INVOICE, NONE, AuditValues.of("reason", "خطأ"), null, "{\"reason\": \"خطأ\"}"),
        arguments(
            CORRECT,
            INVOICE,
            AuditValues.of("totalAmount", new BigDecimal("90")),
            AuditValues.of("totalAmount", new BigDecimal("80")),
            "{\"totalAmount\": \"90.000\"}",
            "{\"totalAmount\": \"80.000\"}"),
        arguments(
            CREATE,
            PAYMENT,
            NONE,
            AuditValues.of("allocations", Map.of("1036", new BigDecimal("50"))),
            null,
            "{\"allocations\": {\"1036\": \"50.000\"}}"),
        arguments(
            VOID, PAYMENT, NONE, AuditValues.of("reason", "خطأ"), null, "{\"reason\": \"خطأ\"}"),
        arguments(
            CORRECT,
            PAYMENT,
            AuditValues.of("amount", new BigDecimal("25")),
            AuditValues.of("amount", new BigDecimal("20")).with("reason", "خطأ"),
            "{\"amount\": \"25.000\", \"reason\": null}",
            "{\"amount\": \"20.000\", \"reason\": \"خطأ\"}"),
        arguments(LOGIN, USER, NONE, NONE, null, null),
        arguments(LOGIN_FAILED, USER, NONE, NONE, null, null),
        arguments(LOCK, USER, NONE, NONE, null, null),
        arguments(PASSWORD_CHANGE, USER, NONE, NONE, null, null),
        arguments(CREATE, USER, NONE, name("أ"), null, "{\"name\": \"أ\"}"),
        arguments(
            UPDATE,
            USER,
            AuditValues.of("role", Role.VIEWER),
            AuditValues.of("role", Role.ADMIN),
            "{\"role\": \"VIEWER\"}",
            "{\"role\": \"ADMIN\"}"),
        arguments(DEACTIVATE, USER, active, inactive, activeJson, inactiveJson),
        arguments(ACTIVATE, USER, inactive, active, inactiveJson, activeJson),
        arguments(
            UPDATE,
            SETTINGS,
            AuditValues.of("lateDays", 30),
            AuditValues.of("lateDays", 45),
            "{\"lateDays\": 30}",
            "{\"lateDays\": 45}"),
        arguments(CREATE, BACKUP, NONE, name("أ"), null, "{\"name\": \"أ\"}"),
        arguments(RESTORE, BACKUP, NONE, name("أ"), null, "{\"name\": \"أ\"}"));
  }

  @ParameterizedTest
  @EnumSource(AuditAction.class)
  void everyActionFitsItsColumn(AuditAction action) {
    assertThat(action.name()).hasSizeLessThanOrEqualTo(30);
  }

  private static AuditValues name(String name) {
    return AuditValues.of("name", name);
  }

  private void record(
      AuditActor actor,
      AuditAction action,
      AuditEntityType type,
      Long id,
      AuditValues before,
      AuditValues after) {
    tx.executeWithoutResult(status -> audit.record(actor, action, type, id, before, after));
  }

  private void saveWithFailingLog(String name) {
    Long id = customers.save(customer(name)).getId();
    audit.record(
        AuditActor.user(NO_SUCH_USER),
        CREATE,
        CUSTOMER,
        id,
        NONE,
        AuditValues.of("fullName", name));
  }

  private static Customer customer(String name) {
    return new Customer(name, "0790000101", null, null, NOW);
  }

  private static String uniqueName() {
    return "زبون " + UUID.randomUUID();
  }

  private Integer customersNamed(String name) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM customers WHERE full_name = ?", Integer.class, name);
  }

  /** An id that no other test uses. The log has no foreign key to the changed row. */
  private static long newEntityId() {
    return 1_000_000_000L + (UUID.randomUUID().getMostSignificantBits() >>> 24);
  }

  private Map<String, Object> onlyLog(AuditEntityType type, Long id) {
    List<Map<String, Object>> logs = logs(type, id);
    assertThat(logs).hasSize(1);
    return logs.getFirst();
  }

  private List<Map<String, Object>> logs(AuditEntityType type, Long id) {
    return jdbc.queryForList(
        """
        SELECT user_id, action, old_values::text AS old_values, new_values::text AS new_values,
               created_at
        FROM audit_logs WHERE entity_type = ? AND entity_id = ?
        """,
        type.name(),
        id);
  }
}

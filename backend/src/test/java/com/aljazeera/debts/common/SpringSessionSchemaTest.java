package com.aljazeera.debts.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** Fails when a Spring Session upgrade changes its tables: that needs a new migration. */
class SpringSessionSchemaTest {

  @Test
  void v2MatchesTheSchemaOfTheSpringSessionVersionInUse() throws IOException {
    assertThat(statements("db/migration/V2__spring_session.sql"))
        .isEqualTo(statements("org/springframework/session/jdbc/schema-postgresql.sql"));
  }

  private static String statements(String path) throws IOException {
    return new ClassPathResource(path)
        .getContentAsString(StandardCharsets.UTF_8)
        .replaceAll("--.*", "")
        .replaceAll("\\s+", "")
        .toUpperCase(Locale.ROOT);
  }
}

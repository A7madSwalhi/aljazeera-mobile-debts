package com.aljazeera.debts;

import org.springframework.boot.SpringApplication;

/** Runs the application against a throwaway PostgreSQL: {@code ./mvnw spring-boot:test-run}. */
public class TestDebtsApplication {

  public static void main(String[] args) {
    SpringApplication.from(DebtsApplication::main)
        .with(TestcontainersConfiguration.class)
        .run(args);
  }
}

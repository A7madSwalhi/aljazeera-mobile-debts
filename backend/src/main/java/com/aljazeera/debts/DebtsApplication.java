package com.aljazeera.debts;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

/** Without the generated user of Spring Boot: accounts come from the database only. */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class DebtsApplication {

  public static void main(String[] args) {
    SpringApplication.run(DebtsApplication.class, args);
  }
}

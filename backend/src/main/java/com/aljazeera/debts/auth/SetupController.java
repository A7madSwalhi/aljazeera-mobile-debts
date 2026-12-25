package com.aljazeera.debts.auth;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The first account. Open to everyone, but only until it exists (FR-19). */
@RestController
@RequestMapping("/api/setup")
class SetupController {

  private final SetupService setup;

  SetupController(SetupService setup) {
    this.setup = setup;
  }

  @GetMapping
  @Access(Permission.PUBLIC)
  SetupStatus status() {
    return new SetupStatus(setup.isRequired());
  }

  @PostMapping
  @Access(Permission.PUBLIC)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void create(@RequestBody SetupRequest request) {
    setup.createFirstAdmin(request);
  }

  record SetupStatus(boolean required) {}
}

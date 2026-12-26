package com.aljazeera.debts.settings;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import java.time.Instant;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The shop settings (FR-21). The backup settings are not part of them here. */
@RestController
@RequestMapping("/api/settings")
class SettingsController {

  private final SettingsService settings;

  SettingsController(SettingsService settings) {
    this.settings = settings;
  }

  @GetMapping
  @Access(Permission.ADMIN)
  SettingsView get() {
    return settings.get();
  }

  /** Answers with the settings as saved, ready for the next change. */
  @PutMapping
  @Access(Permission.ADMIN)
  SettingsView update(
      @RequestBody SettingsRequest request, @AuthenticationPrincipal CurrentUser actor) {
    return settings.update(actor.id(), request);
  }

  /**
   * @param shopPhone null when the shop wrote none
   * @param shopAddress null when the shop wrote none
   * @param updatedAt to send back with the change
   */
  record SettingsView(
      String shopName, String shopPhone, String shopAddress, int lateDays, Instant updatedAt) {}
}

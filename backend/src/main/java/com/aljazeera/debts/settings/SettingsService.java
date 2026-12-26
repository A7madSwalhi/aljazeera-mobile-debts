package com.aljazeera.debts.settings;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.settings.SettingsController.SettingsView;
import java.time.Clock;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reading and changing the shop details, the late days and the daily backup (FR-21). */
@Service
class SettingsService {

  private static final DateTimeFormatter HOURS_AND_MINUTES = DateTimeFormatter.ofPattern("HH:mm");

  private final SettingsRepository settings;
  private final AuditService auditService;
  private final Clock clock;

  SettingsService(SettingsRepository settings, AuditService auditService, Clock clock) {
    this.settings = settings;
    this.auditService = auditService;
    this.clock = clock;
  }

  SettingsView get() {
    return view(settings.current());
  }

  /**
   * Of two users who opened the page together, the second would put the old values back over the
   * change of the first without knowing. So a change of settings that are not the current ones is
   * refused.
   */
  @Transactional
  SettingsView update(Long actorId, SettingsRequest request) {
    String shopName = TypedText.clean(request.shopName());
    String shopPhone = TypedText.toNumberText(request.shopPhone());
    String shopAddress = TypedText.clean(request.shopAddress());
    new FieldErrors()
        .add("shopName", SettingsRules.checkShopName(shopName))
        .add("shopPhone", SettingsRules.checkShopPhone(shopPhone))
        .add("shopAddress", SettingsRules.checkShopAddress(shopAddress))
        .add("lateDays", SettingsRules.checkLateDays(request.lateDays()))
        .add("backupTime", SettingsRules.checkBackupTime(request.backupTime()))
        .add("backupKeep", SettingsRules.checkBackupKeep(request.backupKeep()))
        .throwIfAny();
    int lateDays = SettingsRules.parseCount(request.lateDays()).orElseThrow();
    LocalTime backupTime = SettingsRules.parseBackupTime(request.backupTime()).orElseThrow();
    int backupKeep = SettingsRules.parseCount(request.backupKeep()).orElseThrow();
    shopPhone = shopPhone.isEmpty() ? null : shopPhone;
    shopAddress = shopAddress.isEmpty() ? null : shopAddress;

    Settings current = settings.currentForUpdate();
    // First, so that a retry after a lost answer succeeds
    if (current.getShopName().equals(shopName)
        && Objects.equals(current.getShopPhone(), shopPhone)
        && Objects.equals(current.getShopAddress(), shopAddress)
        && current.getLateDays() == lateDays
        && current.getBackupTime().equals(backupTime)
        && current.getBackupKeep() == backupKeep) {
      return view(current);
    }
    if (!current.getUpdatedAt().equals(request.updatedAt())) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "SETTINGS_CHANGED",
          "تغيّرت الإعدادات بعد أن فتحت الصفحة، ولم يُحفظ تعديلك. اعرض الإعدادات الحالية ثم عدّلها.");
    }
    AuditValues before = describe(current);
    // As exact as the column, because the page sends it back
    current.edit(
        shopName,
        shopPhone,
        shopAddress,
        lateDays,
        backupTime,
        backupKeep,
        clock.instant().truncatedTo(ChronoUnit.MICROS));
    auditService.record(
        AuditActor.user(actorId),
        AuditAction.UPDATE,
        AuditEntityType.SETTINGS,
        current.getId().longValue(),
        before,
        describe(current));
    return view(current);
  }

  private static SettingsView view(Settings settings) {
    return new SettingsView(
        settings.getShopName(),
        settings.getShopPhone(),
        settings.getShopAddress(),
        settings.getLateDays(),
        HOURS_AND_MINUTES.format(settings.getBackupTime()),
        settings.getBackupKeep(),
        settings.getUpdatedAt());
  }

  private static AuditValues describe(Settings settings) {
    return AuditValues.of("shopName", settings.getShopName())
        .with("shopPhone", settings.getShopPhone())
        .with("shopAddress", settings.getShopAddress())
        .with("lateDays", settings.getLateDays())
        .with("backupTime", settings.getBackupTime())
        .with("backupKeep", settings.getBackupKeep());
  }
}

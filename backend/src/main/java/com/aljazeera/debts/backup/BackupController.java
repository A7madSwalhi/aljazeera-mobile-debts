package com.aljazeera.debts.backup;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.backup.BackupQueries.ListView;
import com.aljazeera.debts.backup.BackupQueries.StatusView;
import com.aljazeera.debts.common.ApiException;
import java.sql.SQLException;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The backups (FR-13). Restoring one is a command on the computer of the shop (S-38). */
@RestController
@RequestMapping("/api/backups")
class BackupController {

  private final BackupService service;
  private final BackupQueries queries;

  BackupController(BackupService service, BackupQueries queries) {
    this.service = service;
    this.queries = queries;
  }

  @GetMapping
  @Access(Permission.ADMIN)
  ListView list() {
    return queries.list();
  }

  /** For the warning on every page of an ADMIN. */
  @GetMapping("/status")
  @Access(Permission.ADMIN)
  StatusView status() {
    return queries.status();
  }

  /** Answers when it is complete, with the list as it is then. */
  @PostMapping
  @Access(Permission.ADMIN)
  @ResponseStatus(HttpStatus.CREATED)
  ListView create(@AuthenticationPrincipal CurrentUser actor) throws SQLException {
    Backup backup =
        service
            .create(BackupKind.MANUAL, actor.id())
            .orElseThrow(() ->
                new ApiException(
                    HttpStatus.CONFLICT,
                    "BACKUP_RUNNING",
                    "توجد نسخة احتياطية تعمل الآن. انتظر حتى تكتمل."));
    if (backup.getStatus() == BackupStatus.FAILED) {
      throw new ApiException(
          HttpStatus.INTERNAL_SERVER_ERROR,
          "BACKUP_FAILED",
          "فشلت النسخة الاحتياطية: " + backup.getError() + ".");
    }
    return queries.list();
  }

  /** The number comes from the row, and the name of the file never from the request. */
  @GetMapping("/{id}/file")
  @Access(Permission.ADMIN)
  ResponseEntity<Resource> download(@PathVariable Long id) {
    Resource file = queries.file(id);
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .cacheControl(CacheControl.noStore())
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(file.getFilename()).build().toString())
        .body(file);
  }
}

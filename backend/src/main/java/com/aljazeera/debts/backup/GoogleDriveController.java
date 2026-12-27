package com.aljazeera.debts.backup;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.backup.GoogleConnections.View;
import com.aljazeera.debts.common.ApiException;
import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The copies in the Google Drive of the owner (FR-25). */
@RestController
@RequestMapping("/api/google-drive")
class GoogleDriveController {

  /** Shorter than a browser waits. A longer upload goes on without the page. */
  private static final Duration WAIT = Duration.ofSeconds(60);

  private final GoogleConnections connections;
  private final GoogleUploads uploads;

  GoogleDriveController(GoogleConnections connections, GoogleUploads uploads) {
    this.connections = connections;
    this.uploads = uploads;
  }

  /** Both null to connect again with the saved ones. */
  record ConnectRequest(String clientId, String clientSecret) {

    @Override
    public String toString() {
      return "ConnectRequest";
    }
  }

  @GetMapping
  @Access(Permission.ADMIN)
  View get(@AuthenticationPrincipal CurrentUser actor) {
    return connections.view(actor.id());
  }

  /** Answers with the code to type at Google. */
  @PostMapping("/connection")
  @Access(Permission.ADMIN)
  View connect(@RequestBody ConnectRequest request, @AuthenticationPrincipal CurrentUser actor) {
    return connections.start(actor.id(), request.clientId(), request.clientSecret());
  }

  /** After the code was typed. The state stays CODE while Google has no answer. */
  @PostMapping("/connection/check")
  @Access(Permission.ADMIN)
  View check(@AuthenticationPrincipal CurrentUser actor) {
    return connections.check(actor.id());
  }

  /** The password is saved. */
  @PostMapping("/connection/confirm")
  @Access(Permission.ADMIN)
  View confirm(@AuthenticationPrincipal CurrentUser actor) {
    return connections.confirm(actor.id());
  }

  @DeleteMapping("/connection")
  @Access(Permission.ADMIN)
  View disconnect(@AuthenticationPrincipal CurrentUser actor) {
    return connections.end(actor.id());
  }

  /** Answers when the newest backup is there or failed, or after a minute while it goes on. */
  @PostMapping("/upload")
  @Access(Permission.ADMIN)
  View upload(@AuthenticationPrincipal CurrentUser actor) throws InterruptedException {
    if (connections.view(actor.id()).account() == null) {
      throw new ApiException(
          HttpStatus.CONFLICT, "GOOGLE_NOT_CONNECTED", "النظام غير مربوط مع Google Drive.");
    }
    if (!uploads.startNewest()) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "NO_BACKUP",
          "لا توجد نسخة احتياطية ناجحة لرفعها. اضغط \"نسخة احتياطية الآن\" أولًا.");
    }
    uploads.await(WAIT);
    return connections.view(actor.id());
  }
}

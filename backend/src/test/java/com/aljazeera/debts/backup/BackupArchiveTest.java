package com.aljazeera.debts.backup;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.aljazeera.debts.backup.BackupArchive.Contents;
import com.aljazeera.debts.backup.BackupArchive.Manifest;
import com.aljazeera.debts.backup.BackupArchive.Part;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class BackupArchiveTest {

  private static final String DUMP = "PGDMP rows of the shop";
  private static final Contents CONTENTS = new Contents("3", Map.of("customers", 2L), "150.000");

  @TempDir private Path directory;

  @Test
  void theManifestDescribesTheFile() throws Exception {
    Manifest manifest = BackupArchive.verify(file(archive("a.jpg", "lost.jpg")));

    assertThat(manifest.format()).isEqualTo(1);
    assertThat(manifest.createdAt()).isEqualTo("2026-12-26T20:00:00Z");
    assertThat(manifest.schemaVersion()).isEqualTo("3");
    assertThat(manifest.rows()).containsExactly(Map.entry("customers", 2L));
    assertThat(manifest.totalDebt()).isEqualTo("150.000");
    assertThat(manifest.missingImages()).containsExactly("lost.jpg");
    assertThat(manifest.files())
        .containsExactly(
            new Part("database.dump", 22, sha256(DUMP)),
            new Part("images/a.jpg", 5, sha256("a.jpg")));
  }

  @Test
  void aFileCutAnywhereIsRefused() throws Exception {
    byte[] whole = archive("a.jpg");
    for (int length = 0; length < whole.length; length++) {
      Path cut = file(java.util.Arrays.copyOf(whole, length));
      assertThat(catchThrowable(() -> BackupArchive.verify(cut)))
          .as("%d of %d bytes", length, whole.length)
          .isInstanceOf(BackupException.class);
    }
  }

  /** A changed byte of the dump, of a photo or of the manifest. */
  @ParameterizedTest
  @ValueSource(strings = {"rows of the shop", "a.jpg-content", "150.000", "sha256"})
  void aChangedByteIsRefused(String place) throws Exception {
    byte[] bytes = archiveWith("a.jpg-content");
    int at = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1).indexOf(place);
    assertThat(at).isPositive();
    bytes[at] ^= 1;
    assertThatThrownBy(() -> BackupArchive.verify(file(bytes)))
        .isInstanceOf(BackupException.class)
        .hasMessage("ملف النسخة ناقص أو تالف");
  }

  /** The checksums of these are right. Only their list is not. */
  @Test
  void aNameOutsideTheFolderAnExtraFileOrNoDatabaseIsRefused() throws Exception {
    assertThat(BackupArchive.verify(file(zip(Map.of("database.dump", DUMP), Map.of()))))
        .isNotNull();
    for (String name : List.of("images/../../etc/passwd", "../x.jpg", "/x.jpg", "images/a.sh")) {
      Map<String, String> files = new LinkedHashMap<>();
      files.put("database.dump", DUMP);
      files.put(name, "x");
      assertRefused(zip(files, Map.of()));
    }
    assertRefused(zip(Map.of("database.dump", DUMP), Map.of("images/extra.jpg", "x")));
    assertRefused(zip(Map.of("images/a.jpg", "x"), Map.of()));
  }

  @Test
  void anotherZipIsRefusedAndAMissingFileSaysSo() throws Exception {
    ByteArrayOutputStream other = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(other)) {
      zip.putNextEntry(new ZipEntry("photo.txt"));
    }
    assertRefused(other.toByteArray());
    assertThatThrownBy(() -> BackupArchive.verify(directory.resolve("none.zip")))
        .isInstanceOf(NoSuchFileException.class);
  }

  /** A photo that cannot be read is not the same as one that is missing. */
  @Test
  void aPhotoThatCannotBeReadStopsTheBackup() {
    assertThatThrownBy(() ->
            BackupArchive.write(
                new ByteArrayOutputStream(),
                Instant.EPOCH,
                LocalDateTime.MIN.withYear(2026),
                CONTENTS,
                out -> out.write(DUMP.getBytes(UTF_8)),
                List.of("a.jpg"),
                file -> {
                  throw new IOException("Input/output error");
                }))
        .hasMessage("Input/output error");
  }

  private void assertRefused(byte[] bytes) throws IOException {
    Path file = file(bytes);
    assertThatThrownBy(() -> BackupArchive.verify(file)).isInstanceOf(BackupException.class);
  }

  private static byte[] archive(String... images) throws IOException {
    return write(null, images);
  }

  private static byte[] archiveWith(String content) throws IOException {
    return write(content, "a.jpg");
  }

  /** A photo contains its own name, and the one called lost is not there. */
  private static byte[] write(String content, String... images) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    BackupArchive.write(
        out,
        Instant.parse("2026-12-26T20:00:00Z"),
        LocalDateTime.of(2026, 12, 26, 23, 0),
        CONTENTS,
        target -> target.write(DUMP.getBytes(UTF_8)),
        List.of(images),
        file -> {
          if (file.startsWith("lost")) {
            throw new NoSuchFileException(file);
          }
          return new ByteArrayInputStream((content == null ? file : content).getBytes(UTF_8));
        });
    return out.toByteArray();
  }

  /** With a correct manifest of the first files, and more files that it does not know. */
  private static byte[] zip(Map<String, String> files, Map<String, String> unknown)
      throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      Map<String, String> all = new LinkedHashMap<>(files);
      all.putAll(unknown);
      for (Map.Entry<String, String> file : all.entrySet()) {
        zip.putNextEntry(new ZipEntry(file.getKey()));
        zip.write(file.getValue().getBytes(UTF_8));
      }
      List<Part> parts =
          files.entrySet().stream()
              .map(f -> new Part(f.getKey(), f.getValue().length(), sha256(f.getValue())))
              .toList();
      zip.putNextEntry(new ZipEntry("manifest.json"));
      zip.write(
          new JsonMapper()
              .writeValueAsBytes(new Manifest(1, "now", "3", Map.of(), "0.000", List.of(), parts)));
    }
    return out.toByteArray();
  }

  private Path file(byte[] bytes) throws IOException {
    return Files.write(directory.resolve("backup.zip"), bytes);
  }

  private static String sha256(String text) {
    try {
      return java.util.HexFormat.of()
          .formatHex(
              java.security.MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8)));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}

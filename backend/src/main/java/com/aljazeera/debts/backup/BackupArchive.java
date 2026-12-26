package com.aljazeera.debts.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The format of a backup file: a ZIP with the database, the photos and, last, a manifest with the
 * SHA-256 of each of them. docs/03-system-design/backup.md describes it for the restore.
 */
final class BackupArchive {

  /** Goes up when an older version could not restore the file. */
  static final int FORMAT = 1;

  static final String DATABASE = "database.dump";
  static final String IMAGES = "images/";
  static final String MANIFEST = "manifest.json";

  /** Nothing else is accepted, so that no name in a file can point outside the restored folder. */
  private static final Pattern NAME =
      Pattern.compile(DATABASE.replace(".", "\\.") + "|" + IMAGES + "[A-Za-z0-9_-]+\\.jpg");

  private static final String DAMAGED = "ملف النسخة ناقص أو تالف";
  static final String NEWER = "الملف من إصدار أحدث من هذا النظام. حدّث النظام أولًا";
  private static final JsonMapper JSON = new JsonMapper();

  private BackupArchive() {}

  /**
   * @param schemaVersion the last migration in the database
   * @param rows how many each table has, by its name
   * @param totalDebt what all the customers owe, with three decimals
   */
  record Contents(String schemaVersion, Map<String, Long> rows, String totalDebt) {}

  /**
   * @param missingImages photos that the database names and that were not on the disk
   */
  record Manifest(
      int format,
      String createdAt,
      String schemaVersion,
      Map<String, Long> rows,
      String totalDebt,
      List<String> missingImages,
      List<Part> files) {}

  record Part(String name, long size, String sha256) {}

  @FunctionalInterface
  interface Source {
    void writeTo(OutputStream out) throws IOException;
  }

  /** Where the photos come from. A missing one is a {@link NoSuchFileException}. */
  @FunctionalInterface
  interface Images {
    InputStream open(String file) throws IOException;
  }

  /**
   * @param now for the manifest
   * @param localTime the same moment in the shop, which programs show beside the files in the ZIP
   */
  static void write(
      OutputStream out,
      Instant now,
      LocalDateTime localTime,
      Contents contents,
      Source database,
      List<String> imageFiles,
      Images images)
      throws IOException {
    ZipOutputStream zip = new ZipOutputStream(out);
    // Both the dump and the photos are compressed already
    zip.setLevel(Deflater.NO_COMPRESSION);
    List<Part> parts = new ArrayList<>();
    List<String> missing = new ArrayList<>();
    parts.add(add(zip, DATABASE, localTime, database));
    for (String file : imageFiles) {
      try (InputStream image = images.open(file)) {
        parts.add(add(zip, IMAGES + file, localTime, image::transferTo));
      } catch (NoSuchFileException e) {
        missing.add(file);
      }
    }
    byte[] manifest =
        JSON.writerWithDefaultPrettyPrinter()
            .writeValueAsBytes(
                new Manifest(
                    FORMAT,
                    now.toString(),
                    contents.schemaVersion(),
                    contents.rows(),
                    contents.totalDebt(),
                    missing,
                    parts));
    add(zip, MANIFEST, localTime, target -> target.write(manifest));
    zip.finish();
  }

  private static Part add(ZipOutputStream zip, String name, LocalDateTime time, Source source)
      throws IOException {
    ZipEntry entry = new ZipEntry(name);
    entry.setTimeLocal(time);
    zip.putNextEntry(entry);
    CountingDigest digest = new CountingDigest(zip);
    source.writeTo(digest);
    zip.closeEntry();
    return new Part(name, digest.size, hex(digest.getMessageDigest()));
  }

  /**
   * Reads the whole file and compares every part with the manifest. A file that was cut or changed
   * is a {@link BackupException}.
   */
  static Manifest verify(Path file) throws IOException {
    try (ZipFile zip = open(file)) {
      return verify(zip);
    }
  }

  /** An open file stays readable even if its name is deleted meanwhile. */
  static ZipFile open(Path file) throws IOException {
    try {
      return new ZipFile(file.toFile());
    } catch (ZipException | IllegalArgumentException e) {
      throw new BackupException(DAMAGED, e);
    }
  }

  static Manifest verify(ZipFile zip) throws IOException {
    try {
      ZipEntry last = zip.getEntry(MANIFEST);
      if (last == null) {
        throw new BackupException(DAMAGED);
      }
      Manifest manifest;
      try (InputStream in = zip.getInputStream(last)) {
        byte[] bytes = in.readAllBytes();
        // The manifest has the checksums of the others, and ZipFile does not check its own
        CRC32 crc = new CRC32();
        crc.update(bytes);
        if (crc.getValue() != last.getCrc()) {
          throw new BackupException(DAMAGED);
        }
        manifest = JSON.readValue(bytes, Manifest.class);
      }
      // First: the rest of a newer format may look like damage
      if (manifest != null && manifest.format() > FORMAT) {
        throw new BackupException(NEWER);
      }
      if (manifest == null
          || manifest.format() != FORMAT
          || Stream.of(
                  manifest.createdAt(),
                  manifest.schemaVersion(),
                  manifest.rows(),
                  manifest.totalDebt(),
                  manifest.missingImages(),
                  manifest.files())
              .anyMatch(Objects::isNull)) {
        throw new BackupException(DAMAGED);
      }
      Set<String> names =
          zip.stream().map(ZipEntry::getName).collect(Collectors.toCollection(LinkedHashSet::new));
      names.remove(MANIFEST);
      List<String> expected = manifest.files().stream().map(Part::name).toList();
      if (!names.contains(DATABASE)
          || !List.copyOf(names).equals(expected)
          || !expected.stream().allMatch(name -> NAME.matcher(name).matches())) {
        throw new BackupException(DAMAGED);
      }
      for (Part part : manifest.files()) {
        copy(zip, part, OutputStream.nullOutputStream());
      }
      return manifest;
    } catch (NoSuchFileException | BackupException e) {
      throw e;
    } catch (IOException | JacksonException | IllegalArgumentException e) {
      throw new BackupException(DAMAGED, e);
    }
  }

  /** Compares it again: the file could have changed since it was verified. */
  static void copy(ZipFile zip, Part part, OutputStream out) throws IOException {
    try (DigestInputStream in =
        new DigestInputStream(zip.getInputStream(zip.getEntry(part.name())), sha256())) {
      long size = in.transferTo(out);
      if (size != part.size() || !hex(in.getMessageDigest()).equals(part.sha256())) {
        throw new BackupException(DAMAGED);
      }
    }
  }

  static String sha256(InputStream content) throws IOException {
    try (DigestInputStream in = new DigestInputStream(content, sha256())) {
      in.transferTo(OutputStream.nullOutputStream());
      return hex(in.getMessageDigest());
    }
  }

  private static String hex(MessageDigest digest) {
    return HexFormat.of().formatHex(digest.digest());
  }

  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static final class CountingDigest extends DigestOutputStream {

    private long size;

    CountingDigest(OutputStream out) {
      super(out, sha256());
    }

    @Override
    public void write(int b) throws IOException {
      super.write(b);
      size++;
    }

    @Override
    public void write(byte[] bytes, int from, int length) throws IOException {
      super.write(bytes, from, length);
      size += length;
    }
  }
}

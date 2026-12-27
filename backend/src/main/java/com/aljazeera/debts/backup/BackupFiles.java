package com.aljazeera.debts.backup;

import java.io.BufferedOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The folder of the backup files. A file has its own name only when it is complete, on the disk and
 * read back. Until then it ends with .part, and a failure deletes it.
 *
 * <p>The files hold password hashes and all the customers, so only the account of the application
 * may read them.
 */
@Component
class BackupFiles {

  private static final Logger LOG = LoggerFactory.getLogger(BackupFiles.class);
  private static final String UNFINISHED = ".part";

  /** scripts/copy-backup.sh touches it. */
  private static final String COPIED_OUTSIDE = "last-copy";

  /**
   * Stays free on the disk. PostgreSQL usually writes to the same disk and stops without space, and
   * a backup must never stop the shop from selling.
   */
  static final long RESERVE = 100L * 1024 * 1024;

  /** How much is written between two looks at the free space. */
  private static final int STEP = 4 * 1024 * 1024;

  /** Every name we give. A row of the database that says something else leads to no file. */
  private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9-]*\\.zip");

  private static final boolean POSIX =
      FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

  private final Path directory;

  BackupFiles(@Value("${app.backups-dir}") Path directory) {
    this.directory = directory.toAbsolutePath().normalize();
  }

  /** Returns the size. On any failure nothing of the file stays. */
  long write(String name, BackupArchive.Source content) throws IOException {
    Path target = resolve(name);
    Path part = unfinished(target);
    // Not at the start: a folder that cannot be used must not stop the shop from selling
    Files.createDirectories(directory);
    allowOnlyOwner(directory, "rwx------");
    try {
      try (OutputStream out = new BufferedOutputStream(open(part))) {
        allowOnlyOwner(part, "rw-------");
        content.writeTo(out);
      }
      force(part, StandardOpenOption.WRITE);
      BackupArchive.verify(part);
      Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
      if (POSIX) {
        force(directory, StandardOpenOption.READ);
      }
      return Files.size(target);
    } finally {
      deleteQuietly(part);
    }
  }

  /** Not over a file that is there. */
  OutputStream open(Path part) throws IOException {
    return new WatchedStream(
        Files.newOutputStream(part, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
  }

  /** The same for a file from {@link #scratch}, readable only by the application. */
  OutputStream openScratch(Path scratch) throws IOException {
    OutputStream out = new BufferedOutputStream(open(scratch));
    allowOnlyOwner(scratch, "rw-------");
    return out;
  }

  long freeSpace() throws IOException {
    return Files.getFileStore(directory).getUsableSpace();
  }

  /** Stops before the disk is full. */
  private final class WatchedStream extends FilterOutputStream {

    private long untilNextLook;

    WatchedStream(OutputStream out) {
      super(out);
    }

    @Override
    public void write(int b) throws IOException {
      look(1);
      out.write(b);
    }

    @Override
    public void write(byte[] bytes, int from, int length) throws IOException {
      look(length);
      out.write(bytes, from, length);
    }

    private void look(int length) throws IOException {
      if (untilNextLook <= 0) {
        if (freeSpace() < RESERVE) {
          throw new BackupException("القرص ممتلئ");
        }
        untilNextLook = STEP;
      }
      untilNextLook -= length;
    }
  }

  /** The file, not followed if someone put a link in its place. */
  Path resolve(String name) throws IOException {
    if (!NAME.matcher(name).matches()) {
      throw new BackupException(
          "اكتب اسم الملف وحده كما يظهر في القائمة، دون مجلد، مثل debts-20261226-2300-0a1b2c3d.zip");
    }
    return directory.resolve(name);
  }

  /** An encrypted copy from outside, that the restore command opens. */
  Path resolveEncrypted(String name) throws IOException {
    if (!name.endsWith(EncryptedBackup.EXTENSION)) {
      throw new BackupException("اسم الملف المشفر ينتهي بـ " + EncryptedBackup.EXTENSION);
    }
    return directory.resolve(plainName(name) + EncryptedBackup.EXTENSION);
  }

  /** The name of the backup inside an encrypted file. */
  String plainName(String encrypted) throws IOException {
    String name = stripEncrypted(encrypted);
    resolve(name);
    return name;
  }

  /**
   * An unfinished file beside the backups, only for the application. The one that an interruption
   * left goes first.
   */
  Path scratch(String use) throws IOException {
    Path file = directory.resolve(use + UNFINISHED);
    Files.deleteIfExists(file);
    return file;
  }

  /**
   * Gives a finished scratch file its name, unless the same backup is there already.
   *
   * @throws BackupException if that name has another content
   */
  void adopt(Path scratch, String name) throws IOException {
    Path target = resolve(name);
    if (exists(name)) {
      if (Files.mismatch(scratch, target) != -1) {
        throw new BackupException(
            "في النظام ملف بالاسم نفسه ومحتوى مختلف، فأحدهما تالف. استخدم نسخة أخرى");
      }
      Files.delete(scratch);
      return;
    }
    force(scratch, StandardOpenOption.WRITE);
    Files.move(scratch, target, StandardCopyOption.ATOMIC_MOVE);
  }

  /** The newest first, by the date in the name. */
  List<String> names() throws IOException {
    if (!Files.isDirectory(directory)) {
      return List.of();
    }
    try (Stream<Path> found = Files.list(directory)) {
      return found
          .map(file -> file.getFileName().toString())
          .filter(name -> NAME.matcher(stripEncrypted(name)).matches())
          .sorted(Comparator.reverseOrder())
          .toList();
    }
  }

  private static String stripEncrypted(String name) {
    return name.endsWith(EncryptedBackup.EXTENSION)
        ? name.substring(0, name.length() - EncryptedBackup.EXTENSION.length())
        : name;
  }

  boolean exists(String name) throws IOException {
    return Files.isRegularFile(resolve(name), LinkOption.NOFOLLOW_LINKS);
  }

  /** Whether the file is there with the size it had. Quick, for a list. */
  boolean isComplete(Backup backup) {
    try {
      return exists(backup.getFileName())
          && Long.valueOf(Files.size(resolve(backup.getFileName()))).equals(backup.getSizeBytes());
    } catch (IOException e) {
      return false;
    }
  }

  /**
   * When scripts/copy-backup.sh last found the newest file safe outside the computer. Null while
   * nobody has set that up.
   */
  Instant lastCopiedOutside() {
    try {
      return Files.getLastModifiedTime(directory.resolve(COPIED_OUTSIDE)).toInstant();
    } catch (NoSuchFileException e) {
      return null;
    } catch (IOException e) {
      LOG.warn("The time of the last copy outside the computer cannot be read", e);
      return null;
    }
  }

  /** What an interrupted backup left. Its complete file, if there is one, stays. */
  void deleteUnfinished(String name) throws IOException {
    deleteQuietly(unfinished(resolve(name)));
  }

  void delete(String name) throws IOException {
    Files.deleteIfExists(resolve(name));
  }

  private static Path unfinished(Path target) {
    return target.resolveSibling(target.getFileName() + UNFINISHED);
  }

  private static void force(Path path, StandardOpenOption option) throws IOException {
    try (FileChannel channel = FileChannel.open(path, option)) {
      channel.force(true);
    }
  }

  private static void allowOnlyOwner(Path path, String permissions) throws IOException {
    if (POSIX) {
      Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions));
    }
  }

  private static void deleteQuietly(Path file) {
    try {
      Files.deleteIfExists(file);
    } catch (IOException e) {
      LOG.warn("An unfinished backup was not deleted: {}", file.getFileName(), e);
    }
  }
}

package com.aljazeera.debts.backup;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.function.UnaryOperator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Where the permission of Google and the encryption key are: one file that only the account of the
 * application reads, on a volume of its own. So they are not in the database, a backup or Git.
 */
@Component
class GoogleConnectionFile {

  private static final String NAME = "connection.json";
  private static final JsonMapper JSON = new JsonMapper();

  private final Path directory;

  GoogleConnectionFile(@Value("${app.google-dir}") Path directory) {
    this.directory = directory.toAbsolutePath().normalize();
  }

  /**
   * Null without a connection.
   *
   * @throws IOException when there is one that cannot be read
   */
  synchronized GoogleConnection read() throws IOException {
    byte[] content;
    try {
      content = Files.readAllBytes(directory.resolve(NAME));
    } catch (NoSuchFileException e) {
      return null;
    }
    try {
      GoogleConnection connection = JSON.readValue(content, GoogleConnection.class);
      if (connection == null
          || connection.installation() == null
          || connection.refreshToken() == null
          || connection.key() == null) {
        throw new IOException("The file of the Google connection is not complete");
      }
      return connection;
    } catch (JacksonException e) {
      // Not as the cause: its message quotes the file
      throw new IOException("The file of the Google connection is damaged");
    }
  }

  /** The old one or the new one is there, also when the power goes off. */
  synchronized void write(GoogleConnection connection) throws IOException {
    Files.createDirectories(directory);
    if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
      Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
    }
    // Only for its owner from the start
    Path part = Files.createTempFile(directory, "connection", ".part");
    try {
      Files.write(part, JSON.writeValueAsBytes(connection));
      try (FileChannel channel = FileChannel.open(part, StandardOpenOption.WRITE)) {
        channel.force(true);
      }
      Files.move(
          part,
          directory.resolve(NAME),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(part);
    }
  }

  /** Not if it was ended meanwhile, or belongs to another installation now. */
  synchronized void update(String installation, UnaryOperator<GoogleConnection> change)
      throws IOException {
    GoogleConnection current = read();
    if (current != null && current.installation().equals(installation)) {
      write(change.apply(current));
    }
  }

  synchronized void delete() throws IOException {
    Files.deleteIfExists(directory.resolve(NAME));
  }
}

package com.aljazeera.debts.products;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The files of the photos. They follow the transaction of the caller: the database never names a
 * file that is missing. A crash at a bad moment can only leave a file that nothing uses.
 */
@Component
public class ImageStore {

  private static final Logger LOG = LoggerFactory.getLogger(ImageStore.class);
  private static final String EXTENSION = ".jpg";

  private final Path directory;
  private final List<String> unused = new ArrayList<>();
  private int holds;

  /**
   * Without a usable folder the application does not start, instead of failing at a first photo.
   */
  ImageStore(@Value("${app.images-dir}") Path directory) throws IOException {
    this.directory = Files.createDirectories(directory.toAbsolutePath());
  }

  /** Returns the new name, which has nothing from the user in it. A rollback deletes the files. */
  String save(ProductImage image) {
    String name = newName();
    // Before writing, so that a full disk leaves nothing behind
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            // Not when the result is unknown: the database may name it
            if (status == STATUS_ROLLED_BACK) {
              delete(name);
            }
          }
        });
    write(directory.resolve(name), image.full());
    write(directory.resolve(thumbnailOf(name)), image.thumbnail());
    return name;
  }

  void deleteAfterCommit(String name) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            delete(name);
          }
        });
  }

  /** Empty when the file is missing, for example after only the database was restored. */
  Optional<Resource> find(String name, boolean thumbnail) {
    Resource file = new FileSystemResource(directory.resolve(thumbnail ? thumbnailOf(name) : name));
    return file.exists() ? Optional.of(file) : Optional.empty();
  }

  /** The files of a photo: the full one and the small one. */
  public static List<String> filesOf(String name) {
    return List.of(name, thumbnailOf(name));
  }

  /** For a backup. A missing file is a {@link java.nio.file.NoSuchFileException}. */
  public InputStream open(String file) throws IOException {
    return Files.newInputStream(directory.resolve(file));
  }

  /** Never used before, so the content of a name never changes. */
  public static String newName() {
    return UUID.randomUUID() + EXTENSION;
  }

  /** For a restore, before the database names it. */
  public void add(String file, byte[] content) {
    write(directory.resolve(file), content);
  }

  public boolean exists(String file) {
    return Files.isRegularFile(directory.resolve(file));
  }

  /** After {@link #add}: the names are on the disk too, and survive a power cut. */
  public void force() throws IOException {
    try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
      channel.force(true);
    }
  }

  /** Of all the files. */
  public long size() throws IOException {
    long size = 0;
    try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
      for (Path file : files) {
        size += Files.size(file);
      }
    }
    return size;
  }

  public long freeSpace() throws IOException {
    return Files.getFileStore(directory).getUsableSpace();
  }

  /**
   * Until it is closed, a photo that is replaced or removed stays on the disk. So a backup that
   * holds before it looks at the database finds every photo that the database named then.
   */
  public synchronized Hold holdFiles() {
    holds++;
    return new Hold();
  }

  /** Deletes what became unused in the meantime. After a crash it stays, and nothing uses it. */
  public final class Hold implements AutoCloseable {

    private boolean closed;

    private Hold() {}

    @Override
    public void close() {
      synchronized (ImageStore.this) {
        if (closed) {
          return;
        }
        closed = true;
        if (--holds == 0) {
          unused.forEach(ImageStore.this::deleteFiles);
          unused.clear();
        }
      }
    }
  }

  private static String thumbnailOf(String name) {
    return name.replace(EXTENSION, "-thumb" + EXTENSION);
  }

  /** Under its own name only when it is complete and on the disk. */
  private void write(Path file, byte[] content) {
    try {
      Path temporary = Files.createTempFile(directory, "new-", ".tmp");
      try {
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
          ByteBuffer left = ByteBuffer.wrap(content);
          while (left.hasRemaining()) {
            channel.write(left);
          }
          channel.force(true);
        }
        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
      } finally {
        Files.deleteIfExists(temporary);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private synchronized void delete(String name) {
    if (holds > 0) {
      unused.add(name);
    } else {
      deleteFiles(name);
    }
  }

  /** The change itself is already decided, so a file that stays is not an error for the user. */
  private void deleteFiles(String name) {
    for (String file : filesOf(name)) {
      try {
        Files.deleteIfExists(directory.resolve(file));
      } catch (IOException e) {
        LOG.warn("An unused photo was not deleted: {}", file, e);
      }
    }
  }
}

package com.aljazeera.debts.products;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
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
class ImageStore {

  private static final Logger LOG = LoggerFactory.getLogger(ImageStore.class);
  private static final String EXTENSION = ".jpg";

  private final Path directory;

  /**
   * Without a usable folder the application does not start, instead of failing at a first photo.
   */
  ImageStore(@Value("${app.images-dir}") Path directory) throws IOException {
    this.directory = Files.createDirectories(directory.toAbsolutePath());
  }

  /** Returns the new name, which has nothing from the user in it. A rollback deletes the files. */
  String save(ProductImage image) {
    String name = UUID.randomUUID() + EXTENSION;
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

  /** The change itself is already decided, so a file that stays is not an error for the user. */
  private void delete(String name) {
    for (String file : new String[] {name, thumbnailOf(name)}) {
      try {
        Files.deleteIfExists(directory.resolve(file));
      } catch (IOException e) {
        LOG.warn("An unused photo was not deleted: {}", file, e);
      }
    }
  }
}

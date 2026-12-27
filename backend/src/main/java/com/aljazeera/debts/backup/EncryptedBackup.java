package com.aljazeera.debts.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * A backup that only its password opens, for a place outside the shop (S-46). The format is in
 * docs/03-system-design/backup.md. Only parts of 64 KiB are in memory.
 *
 * <p>Each file has its own key, so the counter of its parts may start from zero. The number of a
 * part and whether it is the last are in its nonce: a part that is moved, repeated or cut off at
 * the end is refused, like one that is changed.
 */
final class EncryptedBackup {

  /** After the name of the backup. */
  static final String EXTENSION = ".enc";

  /** Its last byte is the version. Another key derivation or part size needs a new one. */
  private static final byte[] MAGIC = "DEBTSENC\u0001".getBytes(StandardCharsets.ISO_8859_1);

  private static final int SALT = 16;
  private static final int FILE_ID = 32;
  private static final int CHECK = 32;
  private static final int NAMED = MAGIC.length + SALT + FILE_ID;
  static final int HEADER = NAMED + CHECK;

  static final int PART = 64 * 1024;
  static final int TAG = 16;
  private static final int ITERATIONS = 600_000;

  /** Without the letters and digits that look alike. */
  private static final String CHARACTERS = "abcdefghjkmnpqrstuvwxyz23456789";

  private static final int GROUPS = 5;
  private static final int GROUP = 4;
  private static final SecureRandom RANDOM = new SecureRandom();

  private EncryptedBackup() {}

  /**
   * What opens the files of a connection. It is slow to make from the password, so the application
   * keeps it and not the password.
   */
  record Key(byte[] salt, byte[] secret) {

    @Override
    public String toString() {
      return "Key";
    }
  }

  /** Such as k7mw-p3xd-9hta-re4n-x2fb: about 99 random bits. */
  static String randomPassword() {
    StringBuilder password = new StringBuilder();
    for (int i = 0; i < GROUPS * GROUP; i++) {
      if (i > 0 && i % GROUP == 0) {
        password.append('-');
      }
      password.append(CHARACTERS.charAt(RANDOM.nextInt(CHARACTERS.length())));
    }
    return password.toString();
  }

  /** For a new connection. */
  static Key newKey(String password) {
    return key(password, random(SALT));
  }

  private static Key key(String password, byte[] salt) {
    // As someone copies it from paper: large letters, spaces and no dashes
    char[] typed = password.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "").toCharArray();
    if (typed.length == 0) {
      // PBKDF2 takes an empty one, and that is never ours
      typed = new char[] {'-'};
    }
    PBEKeySpec spec = new PBEKeySpec(typed, salt, ITERATIONS, 256);
    try {
      return new Key(
          salt,
          SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    } finally {
      spec.clearPassword();
    }
  }

  /** The size that a file of this size gets. */
  static long sizeOf(long plain) {
    // The last part may not be empty, except in an empty file
    long parts = Math.max(1, Math.ceilDiv(plain, PART));
    return HEADER + plain + parts * TAG;
  }

  static void encrypt(InputStream in, OutputStream out, Key key) throws IOException {
    byte[] named =
        ByteBuffer.allocate(NAMED).put(MAGIC).put(key.salt()).put(random(FILE_ID)).array();
    out.write(named);
    out.write(check(key, named));
    Parts parts = new Parts(Cipher.ENCRYPT_MODE, key, named);
    copy(in, out, parts, PART);
  }

  /**
   * What it wrote may only be used when it returns: a changed part is noticed when it is reached.
   *
   * @throws BackupException for a wrong password and for a file that is changed or cut off
   */
  static void decrypt(InputStream in, OutputStream out, String password) throws IOException {
    byte[] header = in.readNBytes(HEADER);
    int name = MAGIC.length - 1;
    if (header.length < HEADER || !MessageDigest.isEqual(first(header, name), first(MAGIC, name))) {
      throw new BackupException("هذا ليس ملفًا مشفرًا من هذا النظام، أو أنه تالف");
    }
    if (header[name] != MAGIC[name]) {
      throw new BackupException(BackupArchive.NEWER);
    }
    byte[] named = first(header, NAMED);
    Key key = key(password, Arrays.copyOfRange(named, MAGIC.length, MAGIC.length + SALT));
    byte[] written = Arrays.copyOfRange(header, NAMED, HEADER);
    if (!MessageDigest.isEqual(written, check(key, named))) {
      throw new BackupException("كلمة سر التشفير غير صحيحة، أو أن الملف تالف");
    }
    copy(in, out, new Parts(Cipher.DECRYPT_MODE, key, named), PART + TAG);
  }

  /** One part ahead, to know which one is the last. */
  private static void copy(InputStream in, OutputStream out, Parts parts, int size)
      throws IOException {
    byte[] part = in.readNBytes(size);
    boolean last;
    do {
      byte[] next = in.readNBytes(size);
      last = next.length == 0;
      out.write(parts.next(part, last));
      part = next;
    } while (!last);
  }

  private static final class Parts {

    private final int mode;
    private final SecretKey key;
    private final byte[] named;
    private long number;

    Parts(int mode, Key key, byte[] named) {
      this.mode = mode;
      this.key = new SecretKeySpec(derive(key, named, "parts"), "AES");
      this.named = named;
    }

    byte[] next(byte[] part, boolean last) throws BackupException {
      byte[] nonce = ByteBuffer.allocate(12).putInt(last ? 1 : 0).putLong(number++).array();
      try {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG * 8, nonce));
        cipher.updateAAD(named);
        return cipher.doFinal(part);
      } catch (AEADBadTagException e) {
        throw new BackupException("ملف النسخة ناقص أو تالف", e);
      } catch (GeneralSecurityException e) {
        // Decrypting fewer bytes than a tag has
        if (mode == Cipher.DECRYPT_MODE) {
          throw new BackupException("ملف النسخة ناقص أو تالف", e);
        }
        throw new IllegalStateException(e);
      }
    }
  }

  /** Tells a wrong password from a good one before anything is decrypted. */
  private static byte[] check(Key key, byte[] named) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(derive(key, named, "header"), "HmacSHA256"));
      return mac.doFinal(named);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The random part of the header is new for each file, and so are its keys. */
  private static byte[] derive(Key key, byte[] named, String use) {
    try {
      return KDF.getInstance("HKDF-SHA256")
          .deriveData(
              HKDFParameterSpec.ofExtract()
                  .addIKM(key.secret())
                  .addSalt(named)
                  .thenExpand(use.getBytes(StandardCharsets.US_ASCII), 32));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  private static byte[] first(byte[] bytes, int count) {
    return Arrays.copyOf(bytes, count);
  }

  private static byte[] random(int count) {
    byte[] bytes = new byte[count];
    RANDOM.nextBytes(bytes);
    return bytes;
  }
}

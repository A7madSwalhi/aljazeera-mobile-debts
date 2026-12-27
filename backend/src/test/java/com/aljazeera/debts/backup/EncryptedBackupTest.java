package com.aljazeera.debts.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EncryptedBackupTest {

  private static final String PASSWORD = EncryptedBackup.randomPassword();
  private static final EncryptedBackup.Key KEY = EncryptedBackup.newKey(PASSWORD);
  private static final int PART = EncryptedBackup.PART;
  private static final int SEALED = PART + EncryptedBackup.TAG;

  /** On both sides of the edge of a part. */
  @ParameterizedTest
  @ValueSource(ints = {0, 1, PART - 1, PART, PART + 1, 3 * PART, 3 * PART + 7})
  void theSameBytesComeBack(int size) throws IOException {
    byte[] plain = random(size);
    byte[] encrypted = encrypt(plain);
    assertThat(encrypted).hasSize((int) EncryptedBackup.sizeOf(size));
    assertThat(decrypt(encrypted, PASSWORD)).isEqualTo(plain);
  }

  @Test
  void thePasswordMayBeTypedAsFromPaper() throws IOException {
    byte[] plain = random(100);
    String typed = "  " + PASSWORD.toUpperCase().replace('-', ' ') + " ";
    assertThat(decrypt(encrypt(plain), typed)).isEqualTo(plain);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "abcd-efgh-jkmn-pqrs-tuvw", "كلمة سر"})
  void aWrongPasswordWritesNothing(String wrong) throws IOException {
    byte[] encrypted = encrypt(random(100));
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    assertThatThrownBy(
            () -> EncryptedBackup.decrypt(new ByteArrayInputStream(encrypted), out, wrong))
        .isInstanceOf(BackupException.class)
        .hasMessageContaining("كلمة سر التشفير غير صحيحة");
    assertThat(out.size()).isZero();
  }

  /** Every byte of the header, and one in each part. */
  @Test
  void aChangedByteIsRefusedWhereverItIs() throws IOException {
    byte[] encrypted = encrypt(random(2 * PART + 10));
    int parts = EncryptedBackup.HEADER;
    int[] places = {
      0, 8, 9, 30, parts - 1, parts, parts + SEALED - 1, parts + SEALED, encrypted.length - 1
    };
    for (int place : places) {
      byte[] changed = encrypted.clone();
      changed[place] ^= 1;
      refused(changed);
    }
  }

  @Test
  void aFileThatIsCutLongerOrInAnotherOrderIsRefused() throws IOException {
    byte[] encrypted = encrypt(random(3 * PART));
    int first = EncryptedBackup.HEADER;
    // Also exactly between two parts, where each part alone is good
    for (int length :
        new int[] {
          0, 5, first, first + 3, first + SEALED, encrypted.length - SEALED, encrypted.length - 1
        }) {
      refused(Arrays.copyOf(encrypted, length));
    }
    refused(Arrays.copyOf(encrypted, encrypted.length + 1));

    byte[] swapped = encrypted.clone();
    System.arraycopy(encrypted, first, swapped, first + SEALED, SEALED);
    System.arraycopy(encrypted, first + SEALED, swapped, first, SEALED);
    refused(swapped);

    // A good part of another file with the same password
    byte[] mixed = encrypted.clone();
    System.arraycopy(encrypt(random(3 * PART)), first, mixed, first, SEALED);
    refused(mixed);
  }

  @Test
  void aFileOfANewerVersionSaysSo() throws IOException {
    byte[] encrypted = encrypt(random(10));
    encrypted[8] = 2;
    assertThatThrownBy(() -> decrypt(encrypted, PASSWORD)).hasMessage(BackupArchive.NEWER);
  }

  @Test
  void thePasswordsAreLongAndDifferentAndTheSameFileNeverLooksTheSame() throws IOException {
    Set<String> passwords = new HashSet<>();
    for (int i = 0; i < 1000; i++) {
      passwords.add(EncryptedBackup.randomPassword());
    }
    assertThat(passwords)
        .hasSize(1000)
        .allMatch(password -> password.matches("([a-hjkmnp-z2-9]{4}-){4}[a-hjkmnp-z2-9]{4}"));
    byte[] plain = random(50);
    assertThat(encrypt(plain)).isNotEqualTo(encrypt(plain));
    assertThat(KEY.toString()).isEqualTo("Key");
  }

  /** 300 MB through a few parts of memory: more than the whole restore command may use. */
  @Test
  void aBigFileIsNotLoaded() throws IOException {
    long size = 300L * 1024 * 1024;
    long[] largest = {0, 0};
    InputStream zeros =
        new InputStream() {
          private long left = size;

          @Override
          public int read() {
            throw new AssertionError();
          }

          @Override
          public int read(byte[] target, int from, int length) {
            largest[0] = Math.max(largest[0], length);
            int count = (int) Math.min(left, length);
            left -= count;
            return count == 0 && length > 0 ? -1 : count;
          }
        };
    OutputStream counter =
        new OutputStream() {
          @Override
          public void write(int b) {
            throw new AssertionError();
          }

          @Override
          public void write(byte[] bytes, int from, int length) {
            largest[1] += length;
          }
        };
    EncryptedBackup.encrypt(zeros, counter, KEY);
    assertThat(largest[0]).isLessThanOrEqualTo(PART);
    assertThat(largest[1]).isEqualTo(EncryptedBackup.sizeOf(size));
  }

  private static void refused(byte[] file) {
    assertThatThrownBy(() -> decrypt(file, PASSWORD)).isInstanceOf(BackupException.class);
  }

  private static byte[] encrypt(byte[] plain) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    EncryptedBackup.encrypt(new ByteArrayInputStream(plain), out, KEY);
    return out.toByteArray();
  }

  private static byte[] decrypt(byte[] encrypted, String password) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    EncryptedBackup.decrypt(new ByteArrayInputStream(encrypted), out, password);
    return out.toByteArray();
  }

  private static byte[] random(int size) {
    byte[] bytes = new byte[size];
    new Random(size).nextBytes(bytes);
    return bytes;
  }
}

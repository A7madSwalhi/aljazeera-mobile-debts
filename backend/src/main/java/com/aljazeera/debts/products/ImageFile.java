package com.aljazeera.debts.products;

import static java.nio.charset.StandardCharsets.ISO_8859_1;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;

/**
 * What the bytes of an uploaded file say before it is decoded. The decoders accept a file that was
 * cut in the middle, and do not say how a phone was held, so both are read here.
 */
final class ImageFile {

  enum Format {
    JPEG,
    PNG,
    WEBP
  }

  private static final int ORIENTATION_TAG = 0x0112;
  private static final int SHORT_TYPE = 3;
  private static final String EXIF_PREFIX = "Exif\0\0";

  private final byte[] bytes;
  private final Format format;
  private boolean complete;
  private int orientation = 1;
  private long framePixels;

  private ImageFile(byte[] bytes, Format format) {
    this.bytes = bytes;
    this.format = format;
  }

  /** Empty when it is not one of the formats, whatever its name says (TC-22). */
  static Optional<ImageFile> inspect(byte[] bytes) {
    ImageFile file;
    if (startsWith(bytes, 0, "\u00ff\u00d8\u00ff")) {
      file = new ImageFile(bytes, Format.JPEG);
      file.readJpeg();
    } else if (startsWith(bytes, 0, "\u0089PNG\r\n\u001a\n")) {
      file = new ImageFile(bytes, Format.PNG);
      file.readPng();
    } else if (startsWith(bytes, 0, "RIFF") && startsWith(bytes, 8, "WEBP")) {
      file = new ImageFile(bytes, Format.WEBP);
      file.readWebp();
    } else {
      return Optional.empty();
    }
    return Optional.of(file);
  }

  Format format() {
    return format;
  }

  /** Whether the file reaches its own end. */
  boolean complete() {
    return complete;
  }

  /** How to turn the photo to stand upright: the EXIF value, from 1 (as it is) to 8. */
  int orientation() {
    return orientation;
  }

  /** The largest picture inside a WebP, which can be larger than the size it declares. */
  long framePixels() {
    return framePixels;
  }

  /** Segments until the end marker. The picture data is between them, without a length. */
  private void readJpeg() {
    int at = 2;
    while (at + 1 < bytes.length) {
      int marker = bytes[at + 1] & 0xff;
      // Not a marker: picture data, a stuffed zero, a restart, or padding
      if (bytes[at] != (byte) 0xff
          || marker == 0
          || marker == 0xff
          || (marker >= 0xd0 && marker <= 0xd7)) {
        at++;
        continue;
      }
      if (marker == 0xd9) {
        complete = true;
        return;
      }
      if (at + 4 > bytes.length) {
        return;
      }
      int length = ((bytes[at + 2] & 0xff) << 8) | (bytes[at + 3] & 0xff);
      if (marker == 0xe1 && startsWith(bytes, at + 4, EXIF_PREFIX)) {
        readExif(at + 4, length - 2);
      }
      at += 2 + length;
    }
  }

  private void readPng() {
    ByteBuffer buffer = ByteBuffer.wrap(bytes);
    long at = 8;
    // Length, name, content and checksum
    while (at + 12 <= bytes.length) {
      int start = (int) at;
      long length = Integer.toUnsignedLong(buffer.getInt(start));
      if (at + 12 + length > bytes.length) {
        return;
      }
      if (startsWith(bytes, start + 4, "IEND")) {
        complete = true;
        return;
      }
      if (startsWith(bytes, start + 4, "eXIf")) {
        readExif(start + 8, (int) length);
      }
      at += 12 + length;
    }
  }

  private void readWebp() {
    ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    long end = 8 + Integer.toUnsignedLong(buffer.getInt(4));
    complete = end <= bytes.length && readWebpChunks(buffer, 12, end, false);
  }

  /**
   * Whether they all fit before the end. A frame has no frames inside it, so this goes one level
   * down at most, whatever the file says.
   */
  private boolean readWebpChunks(ByteBuffer buffer, long from, long end, boolean inFrame) {
    long at = from;
    while (at + 8 <= end) {
      int content = (int) at + 8;
      long length = Integer.toUnsignedLong(buffer.getInt((int) at + 4));
      if (content + length > end) {
        return false;
      }
      switch (new String(bytes, (int) at, 4, ISO_8859_1)) {
        case "VP8 " -> {
          if (length >= 10) {
            addFrame(buffer.getShort(content + 6) & 0x3fff, buffer.getShort(content + 8) & 0x3fff);
          }
        }
        case "VP8L" -> {
          if (length >= 5) {
            int size = buffer.getInt(content + 1);
            addFrame((size & 0x3fff) + 1, ((size >>> 14) & 0x3fff) + 1);
          }
        }
        // A frame of an animation: its place and time, then its own chunks
        case "ANMF" -> {
          if (inFrame
              || length < 16
              || !readWebpChunks(buffer, content + 16L, content + length, true)) {
            return false;
          }
        }
        // The reader makes room for the size that the color profile says, up to two gigabytes
        case "ICCP" -> {
          if (length < 4 || Integer.toUnsignedLong(profileSize(content)) > length) {
            return false;
          }
        }
        case "EXIF" -> readExif(content, (int) length);
        default -> {
          // Colors, transparency and other metadata
        }
      }
      at = content + length + (length & 1);
    }
    return true;
  }

  /** Big-endian, unlike the file around it. */
  private int profileSize(int from) {
    return ByteBuffer.wrap(bytes).getInt(from);
  }

  private void addFrame(long width, long height) {
    framePixels = Math.max(framePixels, width * height);
  }

  /** Only the orientation is read. A broken block means that there is none. */
  private void readExif(int from, int length) {
    int start = startsWith(bytes, from, EXIF_PREFIX) ? from + EXIF_PREFIX.length() : from;
    int size = Math.min(from + length, bytes.length) - start;
    if (size < 8) {
      return;
    }
    ByteBuffer block = ByteBuffer.wrap(bytes, start, size).slice();
    if (block.get(0) == 'I') {
      block.order(ByteOrder.LITTLE_ENDIAN);
    }
    long at = Integer.toUnsignedLong(block.getInt(4));
    if (at + 2 > size) {
      return;
    }
    int entries = Short.toUnsignedInt(block.getShort((int) at));
    at += 2;
    for (int i = 0; i < entries && at + 12 <= size; i++, at += 12) {
      int entry = (int) at;
      if (Short.toUnsignedInt(block.getShort(entry)) == ORIENTATION_TAG
          && block.getShort(entry + 2) == SHORT_TYPE) {
        int value = block.getShort(entry + 8);
        orientation = value >= 1 && value <= 8 ? value : 1;
        return;
      }
    }
  }

  private static boolean startsWith(byte[] bytes, int from, String text) {
    byte[] expected = text.getBytes(ISO_8859_1);
    if (from + expected.length > bytes.length) {
      return false;
    }
    for (int i = 0; i < expected.length; i++) {
      if (bytes[from + i] != expected[i]) {
        return false;
      }
    }
    return true;
  }
}

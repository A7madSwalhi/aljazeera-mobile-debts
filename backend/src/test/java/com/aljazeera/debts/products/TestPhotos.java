package com.aljazeera.debts.products;

import static java.nio.charset.StandardCharsets.ISO_8859_1;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Base64;
import java.util.BitSet;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;

/** Files made in code: no photo of anything real is in the repository. */
final class TestPhotos {

  /** Written inside the metadata, to look for it afterwards. */
  static final String SECRET = "GPS-31.9539N-35.9106E";

  /** From the top left: red, green, then blue, yellow. */
  static final Color[] QUARTERS = {Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW};

  /** The four quarters, 64x48, drawn in a browser and saved as a usual (lossy) WebP. */
  static final byte[] WEBP =
      Base64.getDecoder()
          .decode(
              "UklGRmgCAABXRUJQVlA4WAoAAAAgAAAAPwAALwAASUNDUMgBAAAAAAHIAAAAAAQwAABtbnRyUkdC"
                  + "IFhZWiAH4AABAAEAAAAAAABhY3NwAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAQAA9tYAAQAA"
                  + "AADTLQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAlk"
                  + "ZXNjAAAA8AAAACRyWFlaAAABFAAAABRnWFlaAAABKAAAABRiWFlaAAABPAAAABR3dHB0AAABUAAA"
                  + "ABRyVFJDAAABZAAAAChnVFJDAAABZAAAAChiVFJDAAABZAAAAChjcHJ0AAABjAAAADxtbHVjAAAA"
                  + "AAAAAAEAAAAMZW5VUwAAAAgAAAAcAHMAUgBHAEJYWVogAAAAAAAAb6IAADj1AAADkFhZWiAAAAAA"
                  + "AABimQAAt4UAABjaWFlaIAAAAAAAACSgAAAPhAAAts9YWVogAAAAAAAA9tYAAQAAAADTLXBhcmEA"
                  + "AAAAAAQAAAACZmYAAPKnAAANWQAAE9AAAApbAAAAAAAAAABtbHVjAAAAAAAAAAEAAAAMZW5VUwAA"
                  + "ACAAAAAcAEcAbwBvAGcAbABlACAASQBuAGMALgAgADIAMAAxADZWUDggegAAAHAGAJ0BKkAAMAA+"
                  + "aSiQRaQioZlUAEAGhKAMkNcX4B+AGmA/AD9dOMC7AfsBnfYSv+zmEmcF/Poc7qXCwAD+8MOT6Ig8"
                  + "e5Ww5iwVEBX19EGA8boxjWVi2ssQzsCA9kc7myBvhxtcp4k//MALyi9WlW9EDalsWAqAAAAA");

  private TestPhotos() {}

  static byte[] quarters(String format, int width, int height) {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = image.createGraphics();
    for (int i = 0; i < QUARTERS.length; i++) {
      graphics.setColor(QUARTERS[i]);
      graphics.fillRect(i % 2 * width / 2, i / 2 * height / 2, width / 2, height / 2);
    }
    graphics.dispose();
    return write(image, format);
  }

  static byte[] write(BufferedImage image, String format) {
    ByteArrayOutputStream file = new ByteArrayOutputStream();
    try {
      ImageIO.write(image, format, file);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    return file.toByteArray();
  }

  static BufferedImage read(byte[] file) {
    try {
      return ImageIO.read(new ByteArrayInputStream(file));
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  /** An EXIF block as a phone writes it, in either byte order. */
  static byte[] exif(int orientation, ByteOrder order) {
    byte[] secret = SECRET.getBytes(ISO_8859_1);
    ByteBuffer block = ByteBuffer.allocate(38 + secret.length).order(order);
    block.put((order == ByteOrder.LITTLE_ENDIAN ? "II" : "MM").getBytes(ISO_8859_1));
    block.putShort((short) 42).putInt(8).putShort((short) 2);
    // The description, then the orientation
    block.putShort((short) 0x010e).putShort((short) 2).putInt(secret.length).putInt(38);
    block.putShort((short) 0x0112).putShort((short) 3).putInt(1);
    block.putShort((short) orientation).putShort((short) 0);
    return block.putInt(0).put(secret).array();
  }

  static byte[] jpegWithMetadata(byte[] jpeg, int orientation, ByteOrder order) {
    byte[] exif = join(bytes("Exif\0\0"), exif(orientation, order));
    byte[] xmp = bytes("http://ns.adobe.com/xap/1.0/\0" + SECRET);
    return join(
        Arrays.copyOf(jpeg, 2),
        segment(0xe1, exif),
        segment(0xe1, xmp),
        segment(0xfe, bytes(SECRET)),
        Arrays.copyOfRange(jpeg, 2, jpeg.length),
        // Phones add a video or a second photo after the end
        bytes(SECRET));
  }

  /** With the colors of another kind of screen, as phones do. */
  static byte[] jpegWithColorProfile(byte[] jpeg, ICC_Profile profile) {
    return join(
        Arrays.copyOf(jpeg, 2),
        segment(0xe2, join(bytes("ICC_PROFILE\0\1\1"), profile.getData())),
        Arrays.copyOfRange(jpeg, 2, jpeg.length));
  }

  static byte[] pngWithMetadata(byte[] png, int orientation) {
    // After the signature and the header
    return join(
        Arrays.copyOf(png, 33),
        chunk("eXIf", exif(orientation, ByteOrder.BIG_ENDIAN)),
        chunk("tEXt", bytes("Comment\0" + SECRET)),
        Arrays.copyOfRange(png, 33, png.length));
  }

  static byte[] webpWithMetadata(int orientation) {
    byte[] file =
        riff(
            Arrays.copyOfRange(WEBP, 12, WEBP.length),
            webpChunk("EXIF", exif(orientation, ByteOrder.LITTLE_ENDIAN)),
            webpChunk("XMP ", bytes(SECRET)));
    file[20] |= 0b1100;
    return file;
  }

  /** The header is true and the picture is missing. */
  static byte[] pngOfSize(int width, int height) {
    ByteBuffer header = ByteBuffer.allocate(13).putInt(width).putInt(height);
    header.put(new byte[] {1, 0, 0, 0, 0});
    return join(bytes("\u0089PNG\r\n\u001a\n"), chunk("IHDR", header.array()), chunk("IEND"));
  }

  static byte[] jpegOfSize(int width, int height) {
    byte[] jpeg = quarters("jpeg", 16, 16);
    for (int i = 0; i < jpeg.length; i++) {
      if (jpeg[i] == (byte) 0xff && jpeg[i + 1] == (byte) 0xc0) {
        ByteBuffer.wrap(jpeg).putShort(i + 5, (short) height).putShort(i + 7, (short) width);
        return jpeg;
      }
    }
    throw new IllegalStateException();
  }

  /** A whole WebP of one color. Its size does not grow with the picture: 38 bytes. */
  static byte[] webpOfSize(int width, int height) {
    return riff(webpChunk("VP8L", lossless(width, height)));
  }

  /** It says that it is small, and the picture inside is not. */
  static byte[] webpWithLargerPicture(int width, int height) {
    byte[] header = new byte[10];
    header[4] = 9;
    header[7] = 9;
    return riff(webpChunk("VP8X", header), webpChunk("VP8L", lossless(width, height)));
  }

  static byte[] animatedWebp() {
    byte[] header = new byte[10];
    header[0] = 0b10;
    header[4] = 9;
    header[7] = 9;
    byte[] frame = new byte[16];
    frame[6] = 9;
    frame[9] = 9;
    frame = join(frame, webpChunk("VP8L", lossless(10, 10)));
    return riff(
        webpChunk("VP8X", header),
        webpChunk("ANIM", new byte[6]),
        webpChunk("ANMF", frame),
        webpChunk("ANMF", frame));
  }

  /** The color profile says that it has two gigabytes, and the reader would make room for them. */
  static byte[] webpWithFalseProfileSize() {
    byte[] file = WEBP.clone();
    // After RIFF, VP8X and the name and length of ICCP
    ByteBuffer.wrap(file).putInt(12 + 18 + 8, Integer.MAX_VALUE - 8);
    return file;
  }

  /** A frame inside a frame and so on, up to the largest file that is accepted. */
  static byte[] webpOfNestedFrames() {
    byte[] header = new byte[10];
    header[0] = 0b10;
    int levels = 200_000;
    int level = 8 + 16;
    ByteBuffer frames = ByteBuffer.allocate(levels * level).order(ByteOrder.LITTLE_ENDIAN);
    for (int i = 0; i < levels; i++) {
      frames.put(bytes("ANMF")).putInt(frames.remaining() - 4).put(new byte[16]);
    }
    return riff(webpChunk("VP8X", header), frames.array());
  }

  private static byte[] lossless(int width, int height) {
    // From the lowest bit: size, no transparency, version 0, no transforms, no color cache, no
    // groups, then five codes of one symbol each, so that a pixel takes no bits
    long size = (width - 1) | (long) (height - 1) << 14;
    ByteBuffer data = ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN);
    data.put((byte) 0x2f).putInt((int) size);
    BitSet bits = new BitSet();
    int at = 3;
    for (int symbol : new int[] {80, 200, 40, 255, 0}) {
      bits.set(at);
      bits.set(at + 2);
      for (int bit = 0; bit < 8; bit++) {
        bits.set(at + 3 + bit, (symbol >> bit & 1) == 1);
      }
      at += 11;
    }
    return data.put(bits.toByteArray()).array();
  }

  static byte[] bytes(String text) {
    return text.getBytes(ISO_8859_1);
  }

  static byte[] join(byte[]... parts) {
    ByteArrayOutputStream all = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      all.writeBytes(part);
    }
    return all.toByteArray();
  }

  private static byte[] segment(int marker, byte[] content) {
    int length = content.length + 2;
    byte[] head = {(byte) 0xff, (byte) marker, (byte) (length >> 8), (byte) length};
    return join(head, content);
  }

  private static byte[] chunk(String name, byte... content) {
    byte[] checked = join(bytes(name), content);
    CRC32 checksum = new CRC32();
    checksum.update(checked);
    return join(
        ByteBuffer.allocate(4).putInt(content.length).array(),
        checked,
        ByteBuffer.allocate(4).putInt((int) checksum.getValue()).array());
  }

  private static byte[] webpChunk(String name, byte[] content) {
    return join(bytes(name), littleEndian(content.length), content, new byte[content.length % 2]);
  }

  private static byte[] riff(byte[]... chunks) {
    byte[] content = join(bytes("WEBP"), join(chunks));
    return join(bytes("RIFF"), littleEndian(content.length), content);
  }

  private static byte[] littleEndian(int value) {
    return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array();
  }
}

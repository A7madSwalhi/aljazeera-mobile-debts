package com.aljazeera.debts.products;

import com.aljazeera.debts.common.ApiException;
import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Turns an uploaded file into a photo that is safe to store and serve (NFR-10). The pixels are
 * drawn again into new files, so EXIF, the place of the photo and anything hidden in the file stay
 * behind.
 */
@Component
class ImageProcessor {

  static final int MAX_BYTES = 5 * 1024 * 1024;

  /**
   * A small file can hold a huge picture and fill the memory. The photos of 48 and 50 megapixel
   * phones fit.
   */
  static final long MAX_PIXELS = 50_000_000;

  /** A panorama fits. */
  static final int MAX_SIDE = 20_000;

  /** Sharp at 104 pixels in the form, also on a phone with three dots for a pixel. */
  static final int THUMBNAIL_SIDE = 400;

  private static final float FULL_QUALITY = 0.9f;
  private static final float THUMBNAIL_QUALITY = 0.85f;

  /** One photo at a time: a large one takes hundreds of megabytes while it is open. */
  private final Lock memory = new ReentrantLock();

  ProductImage process(byte[] file) {
    if (file.length > MAX_BYTES) {
      throw refused("IMAGE_TOO_BIG", "حجم الصورة أكبر من 5 ميجابايت");
    }
    ImageFile info =
        ImageFile.inspect(file)
            .orElseThrow(
                () -> refused("IMAGE_TYPE_NOT_ALLOWED", "اختر صورة بصيغة JPG أو PNG أو WebP"));
    if (!info.complete()) {
      throw broken();
    }
    memory.lock();
    try {
      BufferedImage photo = upright(decode(file, info), info.orientation());
      return new ProductImage(
          toJpeg(photo, FULL_QUALITY), toJpeg(thumbnail(photo), THUMBNAIL_QUALITY));
    } catch (IOException e) {
      // In memory, so not a problem of the disk
      throw new IllegalStateException(e);
    } finally {
      memory.unlock();
    }
  }

  private static BufferedImage decode(byte[] file, ImageFile info) {
    ImageReader reader = readerOf(info.format());
    try {
      // Metadata is not even read
      reader.setInput(new MemoryCacheImageInputStream(new ByteArrayInputStream(file)), true, true);
      long width = reader.getWidth(0);
      long height = reader.getHeight(0);
      if (Math.max(width * height, info.framePixels()) > MAX_PIXELS
          || Math.max(width, height) > MAX_SIDE) {
        throw refused("IMAGE_DIMENSIONS", "أبعاد الصورة كبيرة جدًا. اختر صورة أصغر");
      }
      return reader.read(0);
    } catch (ApiException e) {
      throw e;
    } catch (IOException | RuntimeException e) {
      // The readers answer damaged files with many kinds of exceptions
      throw broken();
    } finally {
      reader.dispose();
    }
  }

  private static ImageReader readerOf(ImageFile.Format format) {
    return format == ImageFile.Format.WEBP
        ? new WebPImageReaderSpi().createReaderInstance(null)
        : ImageIO.getImageReadersByFormatName(format.name()).next();
  }

  /** As the photographer saw it, on white where it was transparent: JPEG has neither. */
  private static BufferedImage upright(BufferedImage photo, int orientation) {
    if (orientation == 1 && photo.getType() == BufferedImage.TYPE_3BYTE_BGR) {
      return photo;
    }
    int width = photo.getWidth();
    int height = photo.getHeight();
    AffineTransform turn =
        switch (orientation) {
          case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
          case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
          case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
          case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
          case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
          case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
          case 8 -> new AffineTransform(0, -1, 1, 0, 0, width);
          default -> new AffineTransform();
        };
    boolean sideways = orientation >= 5;
    return draw(
        sideways ? height : width,
        sideways ? width : height,
        graphics -> graphics.drawImage(photo, turn, null));
  }

  /** In halves, because one big step skips pixels and leaves jagged edges. */
  private static BufferedImage thumbnail(BufferedImage photo) {
    BufferedImage image = photo;
    while (Math.max(image.getWidth(), image.getHeight()) > THUMBNAIL_SIDE) {
      BufferedImage larger = image;
      double needed = (double) THUMBNAIL_SIDE / Math.max(larger.getWidth(), larger.getHeight());
      double scale = Math.max(needed, 0.5);
      int width = Math.max(1, (int) Math.round(larger.getWidth() * scale));
      int height = Math.max(1, (int) Math.round(larger.getHeight() * scale));
      image =
          draw(
              width,
              height,
              graphics -> {
                graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.drawImage(larger, 0, 0, width, height, null);
              });
    }
    return image;
  }

  /** A new picture without transparency. */
  private static BufferedImage draw(int width, int height, Consumer<Graphics2D> content) {
    BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
    Graphics2D graphics = result.createGraphics();
    try {
      graphics.setColor(Color.WHITE);
      graphics.fillRect(0, 0, width, height);
      content.accept(graphics);
    } finally {
      graphics.dispose();
    }
    return result;
  }

  private static byte[] toJpeg(BufferedImage image, float quality) throws IOException {
    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
    ByteArrayOutputStream result = new ByteArrayOutputStream();
    try (MemoryCacheImageOutputStream output = new MemoryCacheImageOutputStream(result)) {
      ImageWriteParam parameters = writer.getDefaultWriteParam();
      parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      parameters.setCompressionQuality(quality);
      writer.setOutput(output);
      writer.write(null, new IIOImage(image, null, null), parameters);
    } finally {
      writer.dispose();
    }
    return result.toByteArray();
  }

  private static ApiException broken() {
    return refused("IMAGE_BROKEN", "تعذر فتح الصورة لأنها تالفة أو غير مكتملة. اختر صورة أخرى");
  }

  private static ApiException refused(String code, String message) {
    return new ApiException(
        HttpStatus.UNPROCESSABLE_CONTENT, code, message, Map.of("image", message));
  }
}

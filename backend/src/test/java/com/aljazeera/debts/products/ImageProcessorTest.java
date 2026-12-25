package com.aljazeera.debts.products;

import static com.aljazeera.debts.products.TestPhotos.SECRET;
import static com.aljazeera.debts.products.TestPhotos.WEBP;
import static com.aljazeera.debts.products.TestPhotos.bytes;
import static com.aljazeera.debts.products.TestPhotos.jpegWithMetadata;
import static com.aljazeera.debts.products.TestPhotos.pngWithMetadata;
import static com.aljazeera.debts.products.TestPhotos.quarters;
import static com.aljazeera.debts.products.TestPhotos.read;
import static com.aljazeera.debts.products.TestPhotos.webpWithMetadata;
import static com.aljazeera.debts.products.TestPhotos.write;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.aljazeera.debts.common.ApiException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** NFR-10: what is accepted as a photo, and what is left of it. */
class ImageProcessorTest {

  private final ImageProcessor processor = new ImageProcessor();

  static Stream<byte[]> photos() {
    return Stream.of(quarters("jpeg", 64, 48), quarters("png", 64, 48), WEBP);
  }

  // ---- accepted

  @ParameterizedTest
  @MethodSource("photos")
  void everyFormatBecomesAJpegOfTheSameSize(byte[] file) {
    ProductImage image = processor.process(file);
    for (byte[] result : List.of(image.full(), image.thumbnail())) {
      assertThat(result).startsWith(0xff, 0xd8, 0xff);
      BufferedImage photo = read(result);
      assertThat(photo.getWidth()).isEqualTo(64);
      assertThat(photo.getHeight()).isEqualTo(48);
      assertThat(corners(photo)).containsExactly(TestPhotos.QUARTERS);
    }
  }

  @ParameterizedTest
  @CsvSource({
    "1600, 1200, 400, 300",
    "1200, 1600, 300, 400",
    "401, 401, 400, 400",
    "400, 300, 400, 300",
    "30, 20, 30, 20",
    "5000, 2, 400, 1",
  })
  void theThumbnailIsSmallAndKeepsTheShape(int width, int height, int smallWidth, int smallHeight) {
    ProductImage image = processor.process(quarters("png", width, height));
    BufferedImage small = read(image.thumbnail());
    assertThat(small.getWidth()).isEqualTo(smallWidth);
    assertThat(small.getHeight()).isEqualTo(smallHeight);
    BufferedImage full = read(image.full());
    assertThat(full.getWidth()).isEqualTo(width);
    assertThat(full.getHeight()).isEqualTo(height);
  }

  @ParameterizedTest
  @ValueSource(
      ints = {
        BufferedImage.TYPE_BYTE_GRAY,
        BufferedImage.TYPE_USHORT_GRAY,
        BufferedImage.TYPE_BYTE_BINARY,
        BufferedImage.TYPE_BYTE_INDEXED
      })
  void aPhotoWithFewColorsIsAccepted(int type) {
    BufferedImage gray = new BufferedImage(20, 20, type);
    gray.createGraphics().fillRect(0, 0, 10, 20);
    BufferedImage photo = read(processor.process(write(gray, "png")).full());
    assertThat(corners(photo)).containsExactly(Color.WHITE, Color.BLACK, Color.WHITE, Color.BLACK);
  }

  @Test
  void whatWasTransparentBecomesWhite() {
    BufferedImage clear = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
    BufferedImage photo = read(processor.process(write(clear, "png")).full());
    assertThat(corners(photo)).containsOnly(Color.WHITE);
  }

  /** The profile is dropped, so the numbers must change to look the same without it. */
  @Test
  void theColorsOfAPhoneScreenAreConverted() {
    BufferedImage gray = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = gray.createGraphics();
    graphics.setColor(new Color(128, 128, 128));
    graphics.fillRect(0, 0, 20, 20);
    byte[] file =
        TestPhotos.jpegWithColorProfile(
            write(gray, "jpeg"), ICC_Profile.getInstance(ColorSpace.CS_LINEAR_RGB));
    int red = new Color(read(processor.process(file).full()).getRGB(10, 10)).getRed();
    // Half of the light is 188 in the usual colors
    assertThat(red).isBetween(186, 190);
  }

  @Test
  void anAnimationGivesItsFirstPicture() {
    BufferedImage photo = read(processor.process(TestPhotos.animatedWebp()).full());
    assertThat(photo.getWidth()).isEqualTo(10);
  }

  // ---- metadata

  /** Which corners of the stored picture come to the top left and the top right. */
  @ParameterizedTest
  @CsvSource({
    "1, 0, 1",
    "2, 1, 0",
    "3, 3, 2",
    "4, 2, 3",
    "5, 0, 2",
    "6, 2, 0",
    "7, 3, 1",
    "8, 1, 3",
    // Not in the standard, so the photo stays as it is
    "0, 0, 1",
    "9, 0, 1"
  })
  void aPhoneThatWasTurnedGivesAnUprightPhoto(int orientation, int topLeft, int topRight) {
    byte[] jpeg = quarters("jpeg", 64, 48);
    for (byte[] file :
        List.of(
            jpegWithMetadata(jpeg, orientation, ByteOrder.LITTLE_ENDIAN),
            jpegWithMetadata(jpeg, orientation, ByteOrder.BIG_ENDIAN),
            pngWithMetadata(quarters("png", 64, 48), orientation),
            webpWithMetadata(orientation))) {
      ProductImage image = processor.process(file);
      for (byte[] result : List.of(image.full(), image.thumbnail())) {
        BufferedImage photo = read(result);
        boolean turned = orientation >= 5 && orientation <= 8;
        assertThat(photo.getWidth()).isEqualTo(turned ? 48 : 64);
        assertThat(photo.getHeight()).isEqualTo(turned ? 64 : 48);
        assertThat(Arrays.copyOf(corners(photo), 2))
            .containsExactly(TestPhotos.QUARTERS[topLeft], TestPhotos.QUARTERS[topRight]);
      }
    }
  }

  @Test
  void nothingButThePictureIsKept() {
    for (byte[] file :
        List.of(
            jpegWithMetadata(quarters("jpeg", 64, 48), 6, ByteOrder.LITTLE_ENDIAN),
            pngWithMetadata(quarters("png", 64, 48), 6),
            webpWithMetadata(6))) {
      assertThat(new String(file, ISO_8859_1)).contains(SECRET);
      ProductImage image = processor.process(file);
      for (byte[] result : List.of(image.full(), image.thumbnail())) {
        assertThat(new String(result, ISO_8859_1))
            .doesNotContain(SECRET, "Exif", "http", "\u00ff\u00e1", "\u00ff\u00fe");
      }
    }
  }

  @Test
  void aBrokenExifBlockDoesNotStopThePhoto() {
    byte[] jpeg = quarters("jpeg", 64, 48);
    byte[] file = jpegWithMetadata(jpeg, 6, ByteOrder.BIG_ENDIAN);
    // The place of the first list, far outside the block, then just before its end
    for (int place : new int[] {0xff, 0}) {
      Arrays.fill(file, 2 + 4 + 6 + 4, 2 + 4 + 6 + 8, (byte) place);
      assertThat(read(processor.process(file).full()).getWidth()).isEqualTo(64);
    }
  }

  // ---- refused

  /** TC-22 */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "\u00ff\u00d8",
        "<html><script>alert(1)</script></html>",
        "GIF89a\1\0\1\0\0\0\0;",
        "BM fake",
        "%PDF-1.7",
        "RIFF\4\0\0\0WAVE",
        "RIFF",
        "\u0089PNG"
      })
  void aFileThatIsNotAPhotoIsRefused(String content) {
    refused(bytes(content), "IMAGE_TYPE_NOT_ALLOWED", "اختر صورة بصيغة JPG أو PNG أو WebP");
  }

  /** The first bytes are right and the rest is not. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "\u00ff\u00d8\u00ff\u00e0 text",
        "\u00ff\u00d8\u00ff\u00d9",
        "\u0089PNG\r\n\u001a\n",
        "RIFF\4\0\0\0WEBP",
        "RIFF\14\0\0\0WEBPVP8 \0\0\0\0"
      })
  void aFalseBeginningIsRefused(String content) {
    broken(bytes(content));
  }

  @ParameterizedTest
  @MethodSource("photos")
  void aFileThatWasCutIsRefused(byte[] file) {
    for (int length : new int[] {file.length / 3, file.length / 2, file.length - 2}) {
      broken(Arrays.copyOf(file, length));
    }
  }

  /** Every level is 24 bytes, and following them all would fill the stack. */
  @Test
  void framesInsideFramesAreRefused() {
    byte[] file = TestPhotos.webpOfNestedFrames();
    assertThat(file).hasSizeLessThan(ImageProcessor.MAX_BYTES);
    broken(file);
  }

  @Test
  void aFalseSizeOfTheColorProfileIsRefused() {
    byte[] file = TestPhotos.webpWithFalseProfileSize();
    broken(file);
    // Before the reader sees it: with enough memory the reader would refuse it too
    assertThat(ImageFile.inspect(file).orElseThrow().complete()).isFalse();
  }

  /** The end is there and the middle is not. */
  @Test
  void aDamagedPngIsRefused() {
    byte[] file = quarters("png", 64, 48);
    Arrays.fill(file, 45, file.length - 20, (byte) 0);
    broken(file);
  }

  @Test
  void fiveMegabytesAreAcceptedAndOneByteMoreIsNot() {
    byte[] file = Arrays.copyOf(quarters("jpeg", 64, 48), 5 * 1024 * 1024);
    assertThat(processor.process(file).full()).hasSizeLessThan(5000);
    refused(Arrays.copyOf(file, file.length + 1), "IMAGE_TOO_BIG", "حجم الصورة أكبر من 5 ميجابايت");
  }

  static Stream<byte[]> hugePictures() {
    return Stream.of(
        TestPhotos.pngOfSize(10_000, 5_001),
        TestPhotos.pngOfSize(20_001, 1),
        TestPhotos.pngOfSize(Integer.MAX_VALUE, Integer.MAX_VALUE),
        TestPhotos.jpegOfSize(65_000, 65_000),
        TestPhotos.webpOfSize(16_383, 16_383),
        TestPhotos.webpWithLargerPicture(16_383, 16_383));
  }

  /** Some of them are under 100 bytes and would need gigabytes. */
  @ParameterizedTest
  @MethodSource("hugePictures")
  void aHugePictureInASmallFileIsRefusedBeforeItIsOpened(byte[] file) {
    refused(file, "IMAGE_DIMENSIONS", "أبعاد الصورة كبيرة جدًا. اختر صورة أصغر");
  }

  /** They pass the check of the size, and are refused later because the picture is missing. */
  @Test
  void theLargestAllowedPictureIsOpened() {
    broken(TestPhotos.pngOfSize(10_000, 5_000));
    broken(TestPhotos.pngOfSize(20_000, 1));
  }

  // ---- helpers

  private void broken(byte[] file) {
    refused(file, "IMAGE_BROKEN", "تعذر فتح الصورة لأنها تالفة أو غير مكتملة. اختر صورة أخرى");
  }

  private void refused(byte[] file, String code, String message) {
    assertThatExceptionOfType(ApiException.class)
        .isThrownBy(() -> processor.process(file))
        .satisfies(refusal -> {
          assertThat(refusal.getCode()).isEqualTo(code);
          assertThat(refusal.getStatus().value()).isEqualTo(422);
          assertThat(refusal.getErrors()).isEqualTo(Map.of("image", message));
        });
  }

  /** The middle of each quarter from the top left, as the nearest pure color. */
  private static Color[] corners(BufferedImage photo) {
    int right = photo.getWidth() * 3 / 4;
    int bottom = photo.getHeight() * 3 / 4;
    int left = photo.getWidth() / 4;
    int top = photo.getHeight() / 4;
    return new Color[] {
      pure(photo.getRGB(left, top)),
      pure(photo.getRGB(right, top)),
      pure(photo.getRGB(left, bottom)),
      pure(photo.getRGB(right, bottom))
    };
  }

  private static Color pure(int rgb) {
    Color color = new Color(rgb);
    return new Color(pure8(color.getRed()), pure8(color.getGreen()), pure8(color.getBlue()));
  }

  private static int pure8(int value) {
    assertThat(value).as("a clear color").matches(v -> v < 40 || v > 215);
    return value < 128 ? 0 : 255;
  }
}

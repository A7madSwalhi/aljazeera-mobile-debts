package com.aljazeera.debts.products;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.ApiException;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The photo of a product (NFR-10). */
@RestController
@RequestMapping("/api/products/{id}/image")
class ProductImageController {

  private final ProductService products;
  private final ImageProcessor processor;
  private final ImageStore images;

  ProductImageController(ProductService products, ImageProcessor processor, ImageStore images) {
    this.products = products;
    this.processor = processor;
    this.images = images;
  }

  /**
   * @param size "thumb" for the small one, anything else for the full one
   */
  @GetMapping
  @Access(Permission.PRODUCTS_VIEW)
  ResponseEntity<Resource> show(
      @PathVariable Long id, @RequestParam(defaultValue = "") String size) {
    String name = products.findImage(id).orElseThrow(ProductImageController::notFound);
    Resource file =
        images.find(name, "thumb".equals(size)).orElseThrow(ProductImageController::notFound);
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_JPEG)
        // Kept by the browser of this user but checked every time, so a new photo shows at once
        .cacheControl(CacheControl.noCache().cachePrivate())
        .eTag(name)
        .body(file);
  }

  /**
   * @param body the file itself. Its name and Content-Type are never looked at
   */
  @PutMapping
  @Access(Permission.PRODUCTS_EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void save(@PathVariable Long id, InputStream body, @AuthenticationPrincipal CurrentUser actor)
      throws IOException {
    // One byte more is enough to know that it is too big
    byte[] file = body.readNBytes(ImageProcessor.MAX_BYTES + 1);
    products.saveImage(actor.id(), id, processor.process(file));
  }

  @DeleteMapping
  @Access(Permission.PRODUCTS_EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void remove(@PathVariable Long id, @AuthenticationPrincipal CurrentUser actor) {
    products.removeImage(actor.id(), id);
  }

  private static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "لا توجد صورة لهذه السلعة");
  }
}

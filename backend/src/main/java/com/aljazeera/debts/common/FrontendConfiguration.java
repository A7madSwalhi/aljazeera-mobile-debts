package com.aljazeera.debts.common;

import java.io.IOException;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/** Serves the built frontend, and index.html for its own page addresses such as /customers. */
@Configuration(proxyBeanMethods = false)
class FrontendConfiguration implements WebMvcConfigurer {

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    // No resource cache: it has no size limit, and every unknown address would stay in it
    registry
        .addResourceHandler("/**")
        .addResourceLocations("classpath:/static/")
        // Kept by the browser but checked every time. Otherwise Spring Security forbids keeping it
        .setCacheControl(CacheControl.noCache())
        .resourceChain(false)
        .addResolver(new PageResolver());
  }

  private static class PageResolver extends PathResourceResolver {

    @Override
    protected Resource getResource(String path, Resource location) throws IOException {
      Resource file = super.getResource(path, location);
      return file == null && isPage(path) ? super.getResource("index.html", location) : file;
    }

    /** A missing API, actuator or static file address must stay 404. */
    private static boolean isPage(String path) {
      String first = path.split("/", 2)[0];
      String last = path.substring(path.lastIndexOf('/') + 1);
      return switch (first) {
        case "api", "actuator", "assets" -> false;
        default -> !last.contains(".");
      };
    }
  }
}

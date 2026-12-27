package com.aljazeera.debts.common;

import org.apache.catalina.connector.Connector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * On the shop's network the server itself speaks HTTPS (application-lan.yaml). This adds plain HTTP
 * beside it for the shop computer and the health check. compose.yaml publishes that port on
 * 127.0.0.1 only.
 */
@Configuration(proxyBeanMethods = false)
class PlainHttpConfiguration {

  /** Has no order, so it runs last and finds every setting of the HTTPS connector. */
  @Bean
  @ConditionalOnProperty("app.http-port")
  WebServerFactoryCustomizer<TomcatServletWebServerFactory> plainHttp(
      @Value("${app.http-port}") int port) {
    return factory -> {
      Connector http = new Connector(TomcatServletWebServerFactory.DEFAULT_PROTOCOL);
      http.setPort(port);
      // Spring Boot gives its server.tomcat settings to the first connector only
      factory.getConnectorCustomizers().forEach(customizer -> customizer.customize(http));
      factory.addAdditionalConnectors(http);
    };
  }
}

package com.aljazeera.debts.auth;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Who may call an endpoint: {@code @Access(Permission.CUSTOMERS_VIEW)}. Every controller method has
 * its own, and one without it is refused for everyone. See docs/03-system-design/access.md.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Access {

  Permission value();
}

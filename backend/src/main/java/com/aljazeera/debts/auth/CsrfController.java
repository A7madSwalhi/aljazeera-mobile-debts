package com.aljazeera.debts.auth;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The frontend asks for a token before every request that changes something. */
@RestController
class CsrfController {

  @GetMapping("/api/auth/csrf")
  @Access(Permission.PUBLIC)
  CsrfAnswer csrf(CsrfToken token) {
    return new CsrfAnswer(token.getHeaderName(), token.getToken());
  }

  record CsrfAnswer(String headerName, String token) {

    @Override
    public String toString() {
      return "CsrfAnswer[headerName=" + headerName + "]";
    }
  }
}

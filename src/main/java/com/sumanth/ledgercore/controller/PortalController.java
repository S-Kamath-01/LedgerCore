package com.sumanth.ledgercore.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

@RestController
public class PortalController {
    private String page(String file) throws IOException {
        return new ClassPathResource("portal/" + file).getContentAsString(StandardCharsets.UTF_8);
    }

    @GetMapping(value = "/", produces = "text/html;charset=UTF-8")
    public String landing() throws IOException {
        return page("home.html");
    }

    // Spring Security still handles POST /login. Only the HTML form changes.
    @GetMapping(value = "/login", produces = "text/html;charset=UTF-8")
    public String login(CsrfToken csrf,
            @RequestParam(value = "error", required = false) String error,
            @RequestParam(value = "logout", required = false) String logout) throws IOException {
        String message = error != null ? "Sign-in failed. Check your username and password."
                : logout != null ? "You have signed out." : "";
        return page("login.html")
                .replace("{{notice}}", message)
                .replace("{{parameter}}", HtmlUtils.htmlEscape(csrf.getParameterName()))
                .replace("{{token}}", HtmlUtils.htmlEscape(csrf.getToken()));
    }
}

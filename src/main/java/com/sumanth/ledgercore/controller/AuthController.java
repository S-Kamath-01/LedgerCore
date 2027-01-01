package com.sumanth.ledgercore.controller;

import com.sumanth.ledgercore.dto.CustomerLoginRequest;
import com.sumanth.ledgercore.service.CustomerLoginService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AuthController {
    private final CustomerLoginService service;
    public AuthController(CustomerLoginService service) { this.service = service; }

    @GetMapping("/auth/me")
    public Map<String,Object> me(Authentication auth) {
        return Map.of("username", auth.getName(), "roles",
                auth.getAuthorities().stream().map(a -> a.getAuthority()).toList());
    }

    @GetMapping("/auth/csrf")
    public Map<String,String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @PostMapping("/customers/{id}/login")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> link(@PathVariable("id") long id, @Valid @RequestBody CustomerLoginRequest request) {
        return service.link(id, request);
    }
}

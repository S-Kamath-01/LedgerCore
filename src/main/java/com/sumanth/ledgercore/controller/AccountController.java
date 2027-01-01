package com.sumanth.ledgercore.controller;

import com.sumanth.ledgercore.dto.*;
import com.sumanth.ledgercore.service.AccountService;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {
    private final AccountService service;

    public AccountController(AccountService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> open(@Valid @RequestBody CreateAccountRequest request) {
        AccountResponse account = service.open(request);
        return ResponseEntity.created(URI.create("/api/v1/accounts/" + account.accountId())).body(account);
    }

    @GetMapping("/{id}")
    public AccountResponse details(@PathVariable("id") Long id) {
        return service.details(id);
    }

    @GetMapping("/{id}/balance")
    public BalanceResponse balance(@PathVariable("id") Long id) {
        return service.balance(id);
    }
}

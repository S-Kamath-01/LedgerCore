package com.sumanth.ledgercore.service;

import com.sumanth.ledgercore.dto.*;
import com.sumanth.ledgercore.entity.Account;
import com.sumanth.ledgercore.repository.AccountRepository;
import com.sumanth.ledgercore.repository.CustomerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountService {
    private final AccountRepository accounts;
    private final CustomerRepository customers;

    public AccountService(AccountRepository accounts, CustomerRepository customers) {
        this.accounts = accounts;
        this.customers = customers;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AccountResponse open(CreateAccountRequest request) {
        if (!customers.existsById(request.customerId())) {
            throw new CustomerService.CustomerNotFound();
        }
        return response(accounts.saveAndFlush(new Account(request.customerId())));
    }

    @PreAuthorize("hasAnyRole('ADMIN','CUSTOMER')")
    @Transactional(readOnly = true)
    public AccountResponse details(Long id) {
        return response(visibleAccount(id));
    }

    @PreAuthorize("hasAnyRole('ADMIN','CUSTOMER')")
    @Transactional(readOnly = true)
    public BalanceResponse balance(Long id) {
        Account a = visibleAccount(id);
        return new BalanceResponse(a.getId(), a.getBalance(), "INR");
    }

    private Account visibleAccount(Long id) {
        if (id <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid account ID");
        var auth = SecurityContextHolder.getContext().getAuthentication();
        boolean admin = auth.getAuthorities().stream()
                .anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority()));
        var result = admin ? accounts.findByIdAndAccountType(id, "CUSTOMER")
                           : accounts.findOwned(id, auth.getName());
        // Same result for missing and inaccessible accounts.
        return result.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private AccountResponse response(Account a) {
        return new AccountResponse(a.getId(), a.getCustomerId(), a.getAccountNumber(),
                a.getBalance(), "INR", a.getStatus());
    }
}

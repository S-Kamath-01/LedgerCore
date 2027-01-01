package com.sumanth.ledgercore.service;

import com.sumanth.ledgercore.dto.DirectoryRows.*;
import com.sumanth.ledgercore.dto.Reports.Slice;
import com.sumanth.ledgercore.repository.DirectoryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DirectoryService {
    private final DirectoryRepository repo;
    public DirectoryService(DirectoryRepository repo) { this.repo = repo; }

    @PreAuthorize("hasRole('ADMIN')")
    public BankTotals totals() { return repo.totals(); }

    @PreAuthorize("hasRole('ADMIN')")
    public Slice<CustomerItem> customers(String q, int page) {
        return Slice.of(repo.customers(checked(q,page),page),page,10);
    }

    @PreAuthorize("hasAnyRole('ADMIN','CUSTOMER')")
    public Slice<AccountItem> accounts(String q, int page) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        String owner = admin ? null : auth.getName();
        return Slice.of(repo.accounts(owner,checked(q,page),page),page,10);
    }

    private String checked(String q, int page) {
        if (page < 0 || q.length() > 254) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return q.strip();
    }
}

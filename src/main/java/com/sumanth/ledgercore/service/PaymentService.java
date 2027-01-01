package com.sumanth.ledgercore.service;

import com.sumanth.ledgercore.dto.PaymentReceipt;
import com.sumanth.ledgercore.dto.PaymentRequest.*;
import com.sumanth.ledgercore.repository.PaymentRepository;
import com.sumanth.ledgercore.repository.PaymentRepository.Row;
import com.sumanth.ledgercore.service.PostingRules.Kind;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
public class PaymentService {
    private final PaymentRepository repo;
    public PaymentService(PaymentRepository repo) { this.repo = repo; }

    public record Result(PaymentReceipt receipt, boolean replay) {}

    @PreAuthorize("hasRole('ADMIN')")
    public Result deposit(String key, Cash request) {
        return post(key, Kind.DEPOSIT, repo.cashId(), request.accountId(), request.amount());
    }

    @PreAuthorize("hasRole('CUSTOMER')")
    public Result withdraw(String key, Cash request) {
        return post(key, Kind.WITHDRAWAL, request.accountId(), repo.cashId(), request.amount());
    }

    @PreAuthorize("hasRole('CUSTOMER')")
    public Result transfer(String key, Transfer request) {
        return post(key, Kind.TRANSFER, request.sourceAccountId(), request.destinationAccountId(), request.amount());
    }

    private Result post(String key, Kind kind, long from, long to, BigDecimal value) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}"))
            throw error(BAD_REQUEST, "Invalid Idempotency-Key.");
        if (kind == Kind.TRANSFER && from == to)
            throw error(BAD_REQUEST, "SELF_TRANSFER", "Choose a different destination account.");
        if (from <= 0 || to <= 0 || from == to)
            throw error(BAD_REQUEST, "Use two different positive account IDs.");
        BigDecimal amount;
        try { amount = PostingRules.money(value); }
        catch (IllegalArgumentException ex) { throw error(BAD_REQUEST, ex.getMessage()); }

        String name = SecurityContextHolder.getContext().getAuthentication().getName();
        String role = kind == Kind.DEPOSIT ? "ADMIN" : "CUSTOMER";
        // Serialize a user's requests BEFORE looking up the key. Clear trade-off for this MVP.
        long actor = repo.lockActor(name, role).orElseThrow(() -> error(FORBIDDEN, "Inactive or unknown user."));
        var prior = repo.find(actor, key);
        if (prior.isPresent()) {
            var p = prior.get();
            if (!p.type().equals(kind.name()) || p.sourceAccountId() != from ||
                p.destinationAccountId() != to || p.amount().compareTo(amount) != 0)
                throw error(CONFLICT, "KEY_REUSED", "Idempotency key already used for another request.");
            return new Result(p, true);
        }

        Row low = locked(Math.min(from, to));
        Row high = locked(Math.max(from, to));
        Row source = low.id() == from ? low : high;
        Row destination = low.id() == to ? low : high;
        if (!source.type().equals(kind == Kind.DEPOSIT ? "CASH" : "CUSTOMER") ||
            !destination.type().equals(kind == Kind.WITHDRAWAL ? "CASH" : "CUSTOMER"))
            throw error(NOT_FOUND, "Account unavailable.");
        if (kind != Kind.DEPOSIT && !repo.owns(actor, from))
            throw error(NOT_FOUND, "Account unavailable.");
        if (!source.status().equals("ACTIVE") || !destination.status().equals("ACTIVE"))
            throw error(CONFLICT, "ACCOUNT_INACTIVE", "Both accounts must be active.");

        PostingRules.Balances next;
        try { next = PostingRules.apply(kind, source.balance(), destination.balance(), amount); }
        catch (PostingRules.InsufficientFunds ex) {
            var failure = error(CONFLICT, "INSUFFICIENT_FUNDS", "Insufficient account balance.");
            failure.getBody().setProperty("availableBalance", source.balance().toPlainString());
            throw failure;
        }
        catch (IllegalStateException ex) { throw error(CONFLICT, ex.getMessage()); }

        var receipt = repo.insert(actor, key, kind.name(), from, to, amount);
        repo.setBalance(from, next.source());
        repo.setBalance(to, next.destination());
        repo.entry(receipt.paymentId(), from, "DEBIT", amount);
        repo.entry(receipt.paymentId(), to, "CREDIT", amount);
        repo.audit(actor, receipt);
        return new Result(receipt, false);
    }

    private Row locked(long id) {
        return repo.lock(id).orElseThrow(() -> error(NOT_FOUND, "Account unavailable."));
    }

    private ResponseStatusException error(HttpStatus status, String reason) {
        return error(status, status == NOT_FOUND ? "ACCOUNT_UNAVAILABLE" : "PAYMENT_REJECTED", reason);
    }

    private ResponseStatusException error(HttpStatus status, String code, String reason) {
        var failure = new ResponseStatusException(status, reason);
        failure.getBody().setProperty("code", code);
        return failure;
    }
}

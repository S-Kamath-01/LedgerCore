package com.sumanth.ledgercore.controller;

import com.sumanth.ledgercore.dto.PaymentRequest.*;
import com.sumanth.ledgercore.dto.PaymentReceipt;
import com.sumanth.ledgercore.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ProblemDetail;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PaymentController {
    private final PaymentService service;
    public PaymentController(PaymentService service) { this.service = service; }

    @PostMapping("/deposits")
    public ResponseEntity<PaymentReceipt> deposit(@RequestHeader("Idempotency-Key") String key,
                                                   @Valid @RequestBody Cash body) {
        return respond(service.deposit(key, body));
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<PaymentReceipt> withdraw(@RequestHeader("Idempotency-Key") String key,
                                                    @Valid @RequestBody Cash body) {
        return respond(service.withdraw(key, body));
    }

    @PostMapping("/transfers")
    public ResponseEntity<PaymentReceipt> transfer(@RequestHeader("Idempotency-Key") String key,
                                                    @Valid @RequestBody Transfer body) {
        return respond(service.transfer(key, body));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> rejected(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(ex.getBody());
    }

    private ResponseEntity<PaymentReceipt> respond(PaymentService.Result result) {
        return ResponseEntity.status(result.replay() ? 200 : 201).body(result.receipt());
    }
}

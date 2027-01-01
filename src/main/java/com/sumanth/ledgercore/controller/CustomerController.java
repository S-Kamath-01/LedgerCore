package com.sumanth.ledgercore.controller;

import com.sumanth.ledgercore.dto.CreateCustomerRequest;
import com.sumanth.ledgercore.dto.CustomerResponse;
import com.sumanth.ledgercore.service.CustomerService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.net.URI;

@RestController
@RequestMapping("/api/v1/customers")
public class CustomerController {
    private final CustomerService service;

    public CustomerController(CustomerService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<CustomerResponse> register(@Valid @RequestBody CreateCustomerRequest request) {
        CustomerResponse customer = service.register(request);
        return ResponseEntity.created(URI.create("/api/v1/customers/" + customer.customerId()))
                .body(customer);
    }

    @GetMapping("/{id}")
    public CustomerResponse getById(@PathVariable("id") Long id) {
        return service.getById(id);
    }
}

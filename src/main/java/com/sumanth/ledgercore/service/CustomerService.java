package com.sumanth.ledgercore.service;

import com.sumanth.ledgercore.dto.CreateCustomerRequest;
import com.sumanth.ledgercore.dto.CustomerResponse;
import com.sumanth.ledgercore.entity.Customer;
import com.sumanth.ledgercore.repository.CustomerRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.SQLException;

@Service
@PreAuthorize("hasRole('ADMIN')")
public class CustomerService {
    private final CustomerRepository customers;

    public CustomerService(CustomerRepository customers) {
        this.customers = customers;
    }

    @Transactional
    public CustomerResponse register(CreateCustomerRequest request) {
        if (customers.existsByEmail(request.email())) {
            throw new DuplicateEmail();
        }
        try {
            Customer saved = customers.saveAndFlush(
                    new Customer(request.fullName(), request.email()));
            return response(saved);
        } catch (DataIntegrityViolationException ex) {
            // Two concurrent requests can both pass existsByEmail.
            // For this insert Oracle assigns the ID and USER_ID stays null.
            for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
                if (cause instanceof SQLException sql && sql.getErrorCode() == 1) {
                    throw new DuplicateEmail(ex);
                }
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public CustomerResponse getById(Long id) {
        if (id <= 0) throw new InvalidCustomerId();
        return response(customers.findById(id).orElseThrow(CustomerNotFound::new));
    }

    private CustomerResponse response(Customer customer) {
        return new CustomerResponse(customer.getId(), customer.getFullName(), customer.getEmail());
    }

    public static class CustomerNotFound extends RuntimeException {}
    public static class InvalidCustomerId extends RuntimeException {}
    public static class DuplicateEmail extends RuntimeException {
        public DuplicateEmail() {}
        public DuplicateEmail(Throwable cause) { super(cause); }
    }
}

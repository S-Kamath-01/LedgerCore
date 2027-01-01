package com.sumanth.ledgercore.exception;

import com.sumanth.ledgercore.service.CustomerService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(CustomerService.DuplicateEmail.class)
    public ProblemDetail duplicateEmail() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Email already registered.");
    }

    @ExceptionHandler(CustomerService.CustomerNotFound.class)
    public ProblemDetail missingCustomer() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Customer not found.");
    }

    @ExceptionHandler(CustomerService.InvalidCustomerId.class)
    public ProblemDetail invalidId() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Use a positive customer ID.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail invalidInput(MethodArgumentNotValidException ex) {
        var error = ex.getBindingResult().getFieldError();
        String message = error == null ? "Invalid request." : error.getField() + " " + error.getDefaultMessage();
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, message);
    }
}

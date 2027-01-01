package com.sumanth.ledgercore.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Locale;

public record CreateCustomerRequest(
        @NotBlank @Size(max = 120) String fullName,
        @NotBlank @Email @Size(max = 254) String email) {

    public CreateCustomerRequest {
        if (fullName != null) fullName = fullName.strip();
        if (email != null) email = email.strip().toLowerCase(Locale.ROOT);
    }
}

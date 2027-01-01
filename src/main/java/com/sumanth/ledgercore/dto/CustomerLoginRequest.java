package com.sumanth.ledgercore.dto;

import jakarta.validation.constraints.*;
import java.util.Locale;

public record CustomerLoginRequest(
        @NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9._-]{2,79}") String username,
        @NotBlank @Size(min = 15, max = 128) String password) {
    public CustomerLoginRequest {
        if (username != null) username = username.strip().toLowerCase(Locale.ROOT);
    }

    @Override public String toString() { return "CustomerLoginRequest[redacted]"; }
}

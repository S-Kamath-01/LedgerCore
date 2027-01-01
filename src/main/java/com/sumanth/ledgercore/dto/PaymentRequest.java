package com.sumanth.ledgercore.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public final class PaymentRequest {
    private PaymentRequest() {}

    public record Cash(@NotNull @Positive Long accountId,
                       @NotNull @Positive @Digits(integer=17, fraction=2) BigDecimal amount) {}

    public record Transfer(@NotNull @Positive Long sourceAccountId,
                           @NotNull @Positive Long destinationAccountId,
                           @NotNull @Positive @Digits(integer=17, fraction=2) BigDecimal amount) {}
}

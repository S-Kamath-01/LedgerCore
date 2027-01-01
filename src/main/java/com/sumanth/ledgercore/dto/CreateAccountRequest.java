package com.sumanth.ledgercore.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CreateAccountRequest(@NotNull @Positive Long customerId) {}

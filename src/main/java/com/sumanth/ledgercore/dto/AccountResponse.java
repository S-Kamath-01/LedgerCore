package com.sumanth.ledgercore.dto;

import java.math.BigDecimal;

public record AccountResponse(Long accountId, Long customerId, String accountNumber,
                              BigDecimal balance, String currency, String status) {}

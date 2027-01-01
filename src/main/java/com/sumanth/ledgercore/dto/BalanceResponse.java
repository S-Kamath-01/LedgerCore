package com.sumanth.ledgercore.dto;

import java.math.BigDecimal;

public record BalanceResponse(Long accountId, BigDecimal balance, String currency) {}

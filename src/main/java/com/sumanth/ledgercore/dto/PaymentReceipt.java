package com.sumanth.ledgercore.dto;

import java.math.BigDecimal;

public record PaymentReceipt(long paymentId, String type, long sourceAccountId,
                             long destinationAccountId, BigDecimal amount, String currency) {}

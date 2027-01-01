package com.sumanth.ledgercore.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class PostingRules {
    static final class InsufficientFunds extends IllegalStateException {
        InsufficientFunds() { super("Insufficient account balance."); }
    }

    enum Kind { DEPOSIT, WITHDRAWAL, TRANSFER }
    record Balances(BigDecimal source, BigDecimal destination) {}

    static BigDecimal money(BigDecimal value) {
        if (value == null || value.signum() <= 0 || value.scale() > 2
                || (long) value.precision() - value.scale() > 17) {
            throw new IllegalArgumentException("Use a positive INR amount with up to two decimals.");
        }
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    static Balances apply(Kind kind, BigDecimal source, BigDecimal destination, BigDecimal amount) {
        // Cash is an asset. A customer deposit is a liability of the bank.
        BigDecimal debit = kind == Kind.DEPOSIT ? source.add(amount) : source.subtract(amount);
        BigDecimal credit = kind == Kind.WITHDRAWAL ? destination.subtract(amount) : destination.add(amount);
        if (debit.signum() < 0) throw new InsufficientFunds();
        if (credit.signum() < 0) throw new IllegalStateException("Insufficient cash balance.");
        if (debit.precision() - debit.scale() > 17 || credit.precision() - credit.scale() > 17)
            throw new IllegalStateException("Balance limit exceeded.");
        return new Balances(debit, credit);
    }
}

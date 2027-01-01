package com.sumanth.ledgercore.dto;

import java.math.BigDecimal;

public final class DirectoryRows {
    private DirectoryRows() {}
    public record AccountItem(long accountId, String accountNumber, String fullName,
                              BigDecimal balance, String status) {}
    public record CustomerItem(long customerId, String fullName, String email, boolean linked) {}
    public record BankTotals(long customers, long accounts, BigDecimal balance, long payments) {}
}

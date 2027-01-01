package com.sumanth.ledgercore.dto;

import java.math.BigDecimal;
import java.util.List;

public final class Reports {
    private Reports() {}

    public record Summary(long accountId, BigDecimal balance, BigDecimal deposits, BigDecimal withdrawals,
                          BigDecimal transfersIn, BigDecimal transfersOut, long paymentCount,
                          BigDecimal ledgerBalance, boolean reconciled, String currency) {}
    public record Total(long accountId, BigDecimal grossAmount, String currency) {}
    public record Movement(long paymentId, String type, String side, BigDecimal amount,
                           BigDecimal runningBalance, String createdAt,
                           String counterpartyName, String counterpartyLast4) {}
    public record Entry(long entryId, long paymentId, long accountId, String side,
                        BigDecimal amount, String createdAt) {}
    public record Event(long auditId, long userId, Long paymentId, String eventType, String createdAt) {}
    public record Slice<T>(List<T> items, int page, int size, boolean hasNext) {
        public static <T> Slice<T> of(List<T> rows, int page, int size) {
            int count = Math.min(rows.size(), size);
            return new Slice<>(List.copyOf(rows.subList(0, count)), page, size, rows.size() > size);
        }
    }
}

package com.sumanth.ledgercore.repository;

import com.sumanth.ledgercore.dto.PaymentReceipt;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.util.Optional;

@Repository
public class PaymentRepository {
    private final JdbcTemplate db;
    public PaymentRepository(JdbcTemplate db) { this.db = db; }

    public record Row(long id, String type, String status, BigDecimal balance) {}

    public Optional<Long> lockActor(String username, String role) {
        return db.queryForList("""
                SELECT user_id FROM app_users WHERE username=? AND user_role=? AND enabled=1
                FOR UPDATE
                """, Long.class, username, role).stream().findFirst();
    }

    public long cashId() {
        return db.queryForObject("""
                SELECT account_id FROM accounts WHERE account_number='SYSTEM_CASH' AND account_type='CASH'
                """, Long.class);
    }

    public Optional<Row> lock(long id) {
        return db.query("""
                SELECT account_id, account_type, status, balance FROM accounts
                WHERE account_id=? FOR UPDATE
                """, (r, i) -> new Row(r.getLong(1), r.getString(2), r.getString(3),
                r.getBigDecimal(4)), id).stream().findFirst();
    }

    public boolean owns(long actor, long account) {
        // Keep the customer link stable until the transaction ends.
        return !db.queryForList("""
                SELECT c.customer_id FROM customers c
                JOIN accounts a ON a.customer_id = c.customer_id
                WHERE c.user_id=? AND a.account_id=? FOR UPDATE OF c.user_id
                """, Long.class, actor, account).isEmpty();
    }

    public Optional<PaymentReceipt> find(long actor, String key) {
        return db.query("""
                SELECT payment_id, payment_type, source_account_id, destination_account_id, amount
                FROM payments WHERE initiated_by=? AND idempotency_key=?
                """, (r, i) -> new PaymentReceipt(r.getLong(1), r.getString(2), r.getLong(3),
                r.getLong(4), r.getBigDecimal(5), "INR"), actor, key).stream().findFirst();
    }

    public PaymentReceipt insert(long actor, String key, String type, long from, long to, BigDecimal amount) {
        db.update("""
                INSERT INTO payments(initiated_by,idempotency_key,payment_type,
                source_account_id,destination_account_id,amount) VALUES(?,?,?,?,?,?)
                """, actor, key, type, from, to, amount);
        return find(actor, key).orElseThrow();
    }

    public void setBalance(long account, BigDecimal amount) {
        if (db.update("UPDATE accounts SET balance=? WHERE account_id=?", amount, account) != 1)
            throw new IllegalStateException("Expected one account update");
    }

    public void entry(long payment, long account, String side, BigDecimal amount) {
        db.update("INSERT INTO ledger_entries(payment_id,account_id,entry_type,amount) VALUES(?,?,?,?)",
                payment, account, side, amount);
    }

    public void audit(long actor, PaymentReceipt receipt) {
        db.update("INSERT INTO audit_log(user_id,payment_id,event_type) VALUES(?,?,?)",
                actor, receipt.paymentId(), receipt.type() + "_COMPLETED");
    }
}

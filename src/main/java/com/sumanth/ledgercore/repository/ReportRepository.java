package com.sumanth.ledgercore.repository;

import com.sumanth.ledgercore.dto.Reports.*;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;

@Repository
public class ReportRepository {
    private final JdbcTemplate db;
    public ReportRepository(JdbcTemplate db) { this.db = db; }

    public Summary summary(long id) {
        return db.execute((ConnectionCallback<Summary>) connection -> {
            try (var call = connection.prepareCall("{call GET_ACCOUNT_SUMMARY(?,?,?,?,?,?,?,?)}")) {
                call.setLong(1, id);
                for (int i = 2; i <= 8; i++) call.registerOutParameter(i, Types.NUMERIC);
                call.execute();
                BigDecimal balance = call.getBigDecimal(2);
                BigDecimal ledger = call.getBigDecimal(8);
                return new Summary(id, balance, call.getBigDecimal(3), call.getBigDecimal(4),
                        call.getBigDecimal(5), call.getBigDecimal(6), call.getLong(7),
                        ledger, balance.compareTo(ledger) == 0, "INR");
            }
        });
    }

    public Total total(long id, String type, String from, String until) {
        return db.execute((ConnectionCallback<Total>) connection -> {
            try (var query = connection.prepareStatement("""
                    SELECT get_transaction_total(?, ?,
                        TO_TIMESTAMP_TZ(?, 'YYYY-MM-DD HH24:MI:SS TZH:TZM'),
                        TO_TIMESTAMP_TZ(?, 'YYYY-MM-DD HH24:MI:SS TZH:TZM')) FROM dual
                    """)) {
                query.setLong(1, id);
                query.setString(2, type);
                query.setString(3, from);
                query.setString(4, until);
                try (var result = query.executeQuery()) {
                    if (!result.next()) throw new IllegalStateException("Missing report result");
                    return new Total(id, result.getBigDecimal(1), "INR");
                }
            }
        });
    }

    public Slice<Movement> history(long id, String type, String from, String until, int page, int size) {
        // Compute balances BEFORE filtering. Customer accounts are liabilities.
        String sql = """
                SELECT payment_id, payment_type, entry_type, amount, running_balance, created_at, other_name, other_last4
                FROM (
                    SELECT e.entry_id, e.payment_id, p.payment_type, e.entry_type, e.amount, p.created_at,
                           c.full_name AS other_name, SUBSTR(cp.account_number,-4) AS other_last4,
                           SUM(CASE WHEN e.entry_type='CREDIT' THEN e.amount ELSE -e.amount END)
                           OVER (ORDER BY e.entry_id ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW)
                           AS running_balance
                    FROM ledger_entries e JOIN payments p ON p.payment_id=e.payment_id
                    LEFT JOIN accounts cp ON p.payment_type='TRANSFER'
                        AND cp.account_id=CASE WHEN e.entry_type='DEBIT'
                            THEN p.destination_account_id ELSE p.source_account_id END
                    LEFT JOIN customers c ON c.customer_id=cp.customer_id
                    WHERE e.account_id=?
                ) h WHERE 1=1
                """;
        var args = new ArrayList<Object>();
        args.add(id);
        if (type != null) { sql += " AND payment_type=?"; args.add(type); }
        if (from != null) { sql += " AND created_at >= TO_TIMESTAMP_TZ(?, 'YYYY-MM-DD HH24:MI:SS TZH:TZM')"; args.add(from); }
        if (until != null) { sql += " AND created_at < TO_TIMESTAMP_TZ(?, 'YYYY-MM-DD HH24:MI:SS TZH:TZM')"; args.add(until); }
        sql += " ORDER BY h.entry_id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY";
        args.add((long) page * size);
        args.add(size + 1);
        var rows = db.query(sql, (r,i) -> new Movement(r.getLong(1), r.getString(2), r.getString(3),
                r.getBigDecimal(4), r.getBigDecimal(5), r.getObject(6, OffsetDateTime.class).toString(),
                r.getString(7), r.getString(8)), args.toArray());
        return Slice.of(rows, page, size);
    }

    public Slice<Entry> ledger(Long payment, int page, int size) {
        String sql = "SELECT entry_id,payment_id,account_id,entry_type,amount,created_at FROM ledger_entries"
                + (payment == null ? "" : " WHERE payment_id=?")
                + " ORDER BY entry_id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY";
        return Slice.of(db.query(sql, (r,i) -> new Entry(r.getLong(1),r.getLong(2),r.getLong(3),
                r.getString(4),r.getBigDecimal(5),r.getObject(6,OffsetDateTime.class).toString()),
                parameters(payment,page,size)),page,size);
    }

    public Slice<Event> audit(Long payment, int page, int size) {
        String sql = "SELECT audit_id,user_id,payment_id,event_type,created_at FROM audit_log"
                + (payment == null ? "" : " WHERE payment_id=?")
                + " ORDER BY audit_id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY";
        return Slice.of(db.query(sql, (r,i) -> new Event(r.getLong(1),r.getLong(2),
                r.getObject(3)==null ? null : r.getLong(3),r.getString(4),
                r.getObject(5,OffsetDateTime.class).toString()), parameters(payment,page,size)),page,size);
    }

    private Object[] parameters(Long payment, int page, int size) {
        long offset = (long) page * size;
        return payment == null ? new Object[]{offset,size+1} : new Object[]{payment,offset,size+1};
    }
}

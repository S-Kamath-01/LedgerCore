package com.sumanth.ledgercore.repository;

import com.sumanth.ledgercore.dto.DirectoryRows.*;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DirectoryRepository {
    private final JdbcTemplate db;
    public DirectoryRepository(JdbcTemplate db) { this.db = db; }

    public BankTotals totals() {
        return db.queryForObject("""
                SELECT (SELECT COUNT(*) FROM customers), a.n, a.total,
                       (SELECT COUNT(*) FROM payments)
                FROM (SELECT COUNT(*) n, NVL(SUM(balance),0) total FROM accounts WHERE account_type='CUSTOMER') a
                """, (r,i) -> new BankTotals(r.getLong(1),r.getLong(2),r.getBigDecimal(3),r.getLong(4)));
    }

    public List<AccountItem> accounts(String owner, String term, int page) {
        String sql = """
                SELECT a.account_id,a.account_number,c.full_name,a.balance,a.status
                FROM accounts a JOIN customers c ON c.customer_id=a.customer_id
                WHERE a.account_type='CUSTOMER'
                """;
        var args = new ArrayList<Object>();
        if (owner != null) {
            sql += """
                     AND EXISTS (SELECT 1 FROM app_users u WHERE u.user_id=c.user_id
                        AND u.enabled=1 AND u.user_role='CUSTOMER' AND u.username=?)
                    """;
            args.add(owner);
        }
        if (!term.isEmpty()) {
            sql += " AND (INSTR(LOWER(c.full_name),LOWER(?))>0 OR TO_CHAR(a.account_id)=? OR a.account_number=?)";
            args.add(term); args.add(term); args.add(term);
        }
        args.add(10L*page);
        return db.query(sql+" ORDER BY a.account_id DESC OFFSET ? ROWS FETCH NEXT 11 ROWS ONLY",
            (r,i) -> new AccountItem(r.getLong(1),r.getString(2),r.getString(3),r.getBigDecimal(4),r.getString(5)),
            args.toArray());
    }

    public List<CustomerItem> customers(String term, int page) {
        String sql = "SELECT customer_id,full_name,email,user_id FROM customers";
        var args = new ArrayList<Object>();
        if (!term.isEmpty()) {
            sql += " WHERE INSTR(LOWER(full_name),LOWER(?))>0 OR INSTR(LOWER(email),LOWER(?))>0 OR TO_CHAR(customer_id)=?";
            args.add(term); args.add(term); args.add(term);
        }
        args.add(10L*page);
        return db.query(sql+" ORDER BY customer_id DESC OFFSET ? ROWS FETCH NEXT 11 ROWS ONLY",
            (r,i) -> new CustomerItem(r.getLong(1),r.getString(2),r.getString(3),r.getObject(4)!=null),
            args.toArray());
    }
}

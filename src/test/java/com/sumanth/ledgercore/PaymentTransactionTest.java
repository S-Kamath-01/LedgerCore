package com.sumanth.ledgercore;

import com.sumanth.ledgercore.dto.PaymentReceipt;
import com.sumanth.ledgercore.dto.PaymentRequest.Cash;
import com.sumanth.ledgercore.dto.PaymentRequest.Transfer;
import com.sumanth.ledgercore.repository.PaymentRepository;
import com.sumanth.ledgercore.service.PaymentService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

// Local synthetic Oracle database only. Run without other writers.
// No test-level @Transactional: separate sessions must see committed fixtures.
@SpringBootTest
@Import(PaymentTransactionTest.ProbeConfig.class)
@Execution(ExecutionMode.SAME_THREAD)
class PaymentTransactionTest {
    @Autowired JdbcTemplate db;
    @Autowired PaymentService payments;
    @Autowired PlatformTransactionManager manager;
    @Autowired Probe probe;
    private final String suffix = UUID.randomUUID().toString();
    private final String owner = "tx-owner-" + suffix;
    private final String admin = "tx-admin-" + suffix;
    private long actorId, adminId, customer, a, b, cash;
    private BigDecimal initialCash;
    private boolean seeded;
    private boolean safeToClean = true;

    // Test-only hooks. All SQL operations still use the real PaymentRepository methods.
    static class Probe {
        volatile CyclicBarrier gate;
        final Set<String> sessions = ConcurrentHashMap.newKeySet();
        volatile boolean failAfterAudit;
        volatile long interruptedPayment;
    }

    static class ForcedFailure extends RuntimeException {}

    @TestConfiguration(proxyBeanMethods = false)
    static class ProbeConfig {
        @Bean Probe paymentProbe() { return new Probe(); }

        @Bean @Primary
        PaymentRepository observedPayments(JdbcTemplate db, Probe probe) {
            return new PaymentRepository(db) {
                @Override
                public Optional<Long> lockActor(String username, String role) {
                    CyclicBarrier gate = probe.gate;
                    if (gate != null) {
                        assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                        probe.sessions.add(db.queryForObject(
                                "SELECT SYS_CONTEXT('USERENV','SID') FROM dual", String.class));
                        try {
                            gate.await(15, TimeUnit.SECONDS);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(ex);
                        } catch (BrokenBarrierException | TimeoutException ex) {
                            throw new IllegalStateException("Both transactions must reach the gate", ex);
                        }
                    }
                    return super.lockActor(username, role);
                }

                @Override
                public void audit(long actor, PaymentReceipt receipt) {
                    super.audit(actor, receipt);
                    if (probe.failAfterAudit && receipt.type().equals("TRANSFER")) {
                        probe.interruptedPayment = receipt.paymentId();
                        throw new ForcedFailure();
                    }
                }
            };
        }
    }

    private <T> T as(String name, String role, Supplier<T> work) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(name, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        SecurityContextHolder.setContext(context);
        try { return work.get(); }
        finally { SecurityContextHolder.clearContext(); }
    }

    private long login(String name, String role) {
        db.update("INSERT INTO app_users(username,password_hash,user_role) VALUES(?,?,?)",
                name, "!test-only", role);
        return db.queryForObject("SELECT user_id FROM app_users WHERE username=?", Long.class, name);
    }

    private long account() {
        String number = UUID.randomUUID().toString().replace("-", "");
        db.update("INSERT INTO accounts(customer_id,account_number,account_type) VALUES(?,?,'CUSTOMER')",
                customer, number);
        return db.queryForObject("SELECT account_id FROM accounts WHERE account_number=?", Long.class, number);
    }

    @BeforeEach
    void seed() {
        probe.gate = null;
        probe.sessions.clear();
        probe.failAfterAudit = false;
        probe.interruptedPayment = 0;
        var tx = new TransactionTemplate(manager);
        tx.executeWithoutResult(status -> {
            cash = db.queryForObject("SELECT account_id FROM accounts WHERE account_number='SYSTEM_CASH'", Long.class);
            initialCash = balance(cash);
            actorId = login(owner, "CUSTOMER");
            adminId = login(admin, "ADMIN");
            db.update("INSERT INTO customers(user_id,full_name,email) VALUES(?,?,?)",
                    actorId, "Transaction Test", owner + "@example.test");
            customer = db.queryForObject("SELECT customer_id FROM customers WHERE user_id=?", Long.class, actorId);
            a = account();
            b = account();
            as(admin, "ADMIN", () -> payments.deposit("seed", new Cash(a, new BigDecimal("1000.00"))));
        });
        seeded = true;
    }

    private BigDecimal balance(long id) {
        return db.queryForObject("SELECT balance FROM accounts WHERE account_id=?", BigDecimal.class, id);
    }

    private void check(long id, BigDecimal expected) {
        BigDecimal actual = balance(id);
        assertEquals(0, expected.compareTo(actual), "expected " + expected + " but got " + actual);
    }

    private record Outcome(String status, long id) {}

    private Outcome withdraw(String key) {
        return as(owner, "CUSTOMER", () -> {
            try {
                var result = payments.withdraw(key, new Cash(a, new BigDecimal("700.00")));
                return new Outcome(result.replay() ? "replay" : "created", result.receipt().paymentId());
            } catch (ResponseStatusException ex) {
                assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
                assertEquals("Insufficient account balance.", ex.getReason());
                return new Outcome("insufficient", 0);
            }
        });
    }

    private List<Outcome> race(String key1, String key2) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        probe.gate = new CyclicBarrier(2);
        try {
            var first = pool.submit(() -> withdraw(key1));
            var second = pool.submit(() -> withdraw(key2));
            var results = List.of(first.get(35, TimeUnit.SECONDS), second.get(35, TimeUnit.SECONDS));
            assertEquals(2, probe.sessions.size(), "Expected distinct Oracle sessions");
            return results;
        } finally {
            probe.gate = null;
            pool.shutdownNow();
            safeToClean = false;
            safeToClean = pool.awaitTermination(15, TimeUnit.SECONDS);
            assertTrue(safeToClean, "Workers still active. Inspect fixture " + suffix);
        }
    }

    private void checkOneWithdrawal() {
        check(a, new BigDecimal("300.00"));
        check(cash, initialCash.add(new BigDecimal("300.00")));
        assertEquals(1, count("SELECT COUNT(*) FROM payments WHERE initiated_by=?", actorId));
        long id = db.queryForObject("""
                SELECT payment_id FROM payments WHERE initiated_by=? AND payment_type='WITHDRAWAL'
                AND source_account_id=? AND destination_account_id=? AND amount=700
                """, Long.class, actorId, a, cash);
        assertEquals(2, count("""
                SELECT COUNT(*) FROM ledger_entries WHERE payment_id=? AND amount=700
                AND ((entry_type='DEBIT' AND account_id=?) OR (entry_type='CREDIT' AND account_id=?))
                """, id, a, cash));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_log WHERE payment_id=? AND user_id=?", id, actorId));
    }

    private int count(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args);
    }

    @Test
    void twoWithdrawalsOnlyOneCanSpend() throws Exception {
        var outcomes = race("first", "second");
        assertEquals(List.of("created", "insufficient"), outcomes.stream().map(Outcome::status).sorted().toList());
        checkOneWithdrawal();
    }

    @Test
    void simultaneousRetryReturnsSameReceipt() throws Exception {
        var outcomes = race("retry", "retry");
        assertEquals(List.of("created", "replay"), outcomes.stream().map(Outcome::status).sorted().toList());
        assertEquals(outcomes.get(0).id(), outcomes.get(1).id());
        checkOneWithdrawal();
    }

    @Test
    void failureAfterAuditRollsBackEveryWrite() {
        probe.failAfterAudit = true;
        try {
            assertThrows(ForcedFailure.class, () -> as(owner, "CUSTOMER", () ->
                    payments.transfer("rollback", new Transfer(a, b, new BigDecimal("250.00")))));
        } finally {
            probe.failAfterAudit = false;
        }
        long id = probe.interruptedPayment;
        assertTrue(id > 0, "The test must actually reach the final write");
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            check(a, new BigDecimal("1000.00"));
            check(b, BigDecimal.ZERO);
            assertEquals(0, count("SELECT COUNT(*) FROM payments WHERE payment_id=?", id));
            assertEquals(0, count("SELECT COUNT(*) FROM ledger_entries WHERE payment_id=?", id));
            assertEquals(0, count("SELECT COUNT(*) FROM audit_log WHERE payment_id=?", id));
        });
    }

    @AfterEach
    void clean() {
        if (!seeded || !safeToClean) return;
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            // Reverse only cash effects attributable to this test's two generated identities.
            BigDecimal delta = db.queryForObject("""
                    SELECT NVL(SUM(CASE WHEN source_account_id=? THEN amount
                        WHEN destination_account_id=? THEN -amount ELSE 0 END),0)
                    FROM payments WHERE initiated_by IN (?,?)
                    """, BigDecimal.class, cash, cash, actorId, adminId);
            assertEquals(1, db.update("UPDATE accounts SET balance=balance-? WHERE account_id=? AND account_type='CASH'",
                    delta, cash));
            String ids = "SELECT payment_id FROM payments WHERE initiated_by IN (?,?)";
            db.update("DELETE FROM audit_log WHERE payment_id IN (" + ids + ")", actorId, adminId);
            db.update("DELETE FROM ledger_entries WHERE payment_id IN (" + ids + ")", actorId, adminId);
            db.update("DELETE FROM payments WHERE initiated_by IN (?,?)", actorId, adminId);
            db.update("DELETE FROM accounts WHERE customer_id=? AND account_id IN (?,?)", customer, a, b);
            db.update("DELETE FROM customers WHERE customer_id=? AND user_id=?", customer, actorId);
            db.update("DELETE FROM app_users WHERE user_id IN (?,?) AND username IN (?,?)", actorId, adminId, owner, admin);
            check(cash, initialCash);
        });
    }
}

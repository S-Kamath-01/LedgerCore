package com.sumanth.ledgercore;

import com.sumanth.ledgercore.entity.Account;
import com.sumanth.ledgercore.entity.Customer;
import com.sumanth.ledgercore.repository.AccountRepository;
import com.sumanth.ledgercore.repository.CustomerRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class PaymentApiTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired CustomerRepository customers;
    @Autowired AccountRepository accounts;
    private MockMvc mvc;
    private final String admin = "admin-" + UUID.randomUUID();
    private final String alice = "alice-" + UUID.randomUUID();
    private final String bob = "bob-" + UUID.randomUUID();
    private long a, b, cash;
    private BigDecimal cashBefore;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        addLogin(admin, "ADMIN");
        a = addAccount(alice);
        b = addAccount(bob);
        cash = db.queryForObject("SELECT account_id FROM accounts WHERE account_number='SYSTEM_CASH'", Long.class);
        cashBefore = balance(cash);
    }

    private void addLogin(String name, String role) {
        db.update("INSERT INTO app_users(username,password_hash,user_role) VALUES(?,?,?)", name, "test-only", role);
    }

    private long addAccount(String name) {
        addLogin(name, "CUSTOMER");
        Long id = customers.saveAndFlush(new Customer("Test Customer", name+"@example.test")).getId();
        db.update("UPDATE customers SET user_id=(SELECT user_id FROM app_users WHERE username=?) WHERE customer_id=?",
                name, id);
        return accounts.saveAndFlush(new Account(id)).getId();
    }

    private BigDecimal balance(long id) {
        return db.queryForObject("SELECT balance FROM accounts WHERE account_id=?", BigDecimal.class, id);
    }

    private void check(long id, BigDecimal expected) {
        assertEquals(0, expected.compareTo(balance(id)), "balance for account " + id);
    }

    private ResultActions send(String name, String path, String key, String body) throws Exception {
        return mvc.perform(post("/api/v1/" + path).with(user(name).roles(name.equals(admin) ? "ADMIN" : "CUSTOMER"))
                .with(csrf()).header("Idempotency-Key", key).contentType(APPLICATION_JSON).content(body));
    }

    private String cashBody(long id, String amount) {
        return """
                {"accountId":%d,"amount":%s}
                """.formatted(id, amount);
    }

    private String transfer(long from, long to, String amount) {
        return """
                {"sourceAccountId":%d,"destinationAccountId":%d,"amount":%s}
                """.formatted(from, to, amount);
    }

    private void fund() throws Exception {
        send(admin, "deposits", "fund", cashBody(a,"500")).andExpect(status().isCreated());
    }

    private void checkPosting(String key, long from, long to, int amount) {
        // Account IDs belong to this test. An existing unrelated payment cannot match.
        Long id = db.queryForObject("""
                SELECT payment_id FROM payments WHERE idempotency_key=? AND source_account_id=?
                AND destination_account_id=? AND amount=?
                """, Long.class, key, from, to, amount);
        assertEquals(2, db.queryForObject("""
                SELECT COUNT(*) FROM ledger_entries WHERE payment_id=? AND amount=?
                AND ((account_id=? AND entry_type='DEBIT') OR (account_id=? AND entry_type='CREDIT'))
                """, Integer.class, id, amount, from, to));
        assertEquals(1, db.queryForObject("""
                SELECT COUNT(*) FROM audit_log l JOIN payments p ON p.payment_id=l.payment_id
                WHERE l.payment_id=? AND l.user_id=p.initiated_by
                """, Integer.class, id));
    }

    @Test
    void depositDebitsCash() throws Exception {
        fund();
        check(a, new BigDecimal("500"));
        check(cash, cashBefore.add(new BigDecimal("500")));
        checkPosting("fund", cash, a, 500);
        // The setup used JPA. Clear cached entities before reading JDBC changes through JPA.
        em.clear();
        mvc.perform(get("/api/v1/accounts/" + a + "/balance").with(user(alice).roles("CUSTOMER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(500.0));
    }

    @jakarta.persistence.PersistenceContext jakarta.persistence.EntityManager em;

    @Test
    void withdrawalCreditsCash() throws Exception {
        fund();
        send(alice,"withdrawals","w",cashBody(a,"100")).andExpect(status().isCreated());
        check(a, new BigDecimal("400"));
        check(cash, cashBefore.add(new BigDecimal("400")));
        checkPosting("w", a, cash, 100);
    }

    @Test
    void transferLeavesCashUnchanged() throws Exception {
        fund();
        send(alice,"transfers","t",transfer(a,b,"125")).andExpect(status().isCreated());
        check(a, new BigDecimal("375"));
        check(b, new BigDecimal("125"));
        check(cash, cashBefore.add(new BigDecimal("500")));
        checkPosting("t", a, b, 125);
    }

    @Test
    void rejectedWithdrawalExplainsAvailableBalance() throws Exception {
        fund();
        send(alice,"withdrawals","too-large",cashBody(a,"501"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.detail").value("Insufficient account balance."))
                .andExpect(jsonPath("$.availableBalance").isString());
        check(a, new BigDecimal("500"));
    }

    @Test
    void insufficientFundsLeaveNoPayment() throws Exception {
        send(alice,"withdrawals","w",cashBody(a,"1")).andExpect(status().isConflict());
        check(a, BigDecimal.ZERO);
        check(cash, cashBefore);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM payments WHERE source_account_id=?",Integer.class,a));
    }

    @Test
    void sameKeyReplaysOriginalReceipt() throws Exception {
        fund();
        Long id = db.queryForObject("SELECT payment_id FROM payments WHERE destination_account_id=?", Long.class,a);
        send(admin,"deposits","fund",cashBody(a,"500.00")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(id));
        check(a, new BigDecimal("500"));
        checkPosting("fund", cash, a, 500);
    }

    @Test
    void changedAmountConflicts() throws Exception {
        fund();
        send(admin,"deposits","fund",cashBody(a,"501")).andExpect(status().isConflict());
        check(a, new BigDecimal("500"));
    }

    @Test
    void rejectInvalidAmounts() throws Exception {
        for (String value : new String[]{"0","-1","1.001"}) {
            send(admin,"deposits","bad",cashBody(a,value)).andExpect(status().isBadRequest());
        }
        check(a, BigDecimal.ZERO);
    }

    @Test
    void refuseAnotherCustomersDebit() throws Exception {
        fund();
        send(bob,"transfers","other",transfer(a,b,"1")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_UNAVAILABLE"))
                .andExpect(jsonPath("$.availableBalance").doesNotExist());
        check(a, new BigDecimal("500"));
    }

    @Test
    void rejectSelfTransfer() throws Exception {
        send(alice,"transfers","self",transfer(a,a,"5")).andExpect(status().isBadRequest());
    }

    @Test
    void customerCannotDeposit() throws Exception {
        send(alice,"deposits","bad",cashBody(a,"10")).andExpect(status().isForbidden());
    }

    @Test
    void rejectMissingAccount() throws Exception {
        long missing = db.queryForObject("SELECT MAX(account_id)+1 FROM accounts",Long.class);
        send(admin,"deposits","missing",cashBody(missing,"1")).andExpect(status().isNotFound());
    }

    @Test
    void rejectFrozenDestination() throws Exception {
        fund();
        db.update("UPDATE accounts SET status='FROZEN' WHERE account_id=?", b);
        send(alice,"transfers","frozen",transfer(a,b,"25")).andExpect(status().isConflict());
        check(a, new BigDecimal("500"));
        check(b, BigDecimal.ZERO);
    }
}

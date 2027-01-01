package com.sumanth.ledgercore;

import com.sumanth.ledgercore.entity.Account;
import com.sumanth.ledgercore.entity.Customer;
import com.sumanth.ledgercore.repository.AccountRepository;
import com.sumanth.ledgercore.repository.CustomerRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class ReportApiTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired CustomerRepository customers;
    @Autowired AccountRepository accounts;
    private MockMvc mvc;
    private final String admin = "admin-" + UUID.randomUUID();
    private final String alice = "alice-" + UUID.randomUUID();
    private final String bob = "bob-" + UUID.randomUUID();
    private long a, b;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        addLogin(admin, "ADMIN");
        a = addAccount(alice);
        b = addAccount(bob);
    }

    private void addLogin(String name, String role) {
        db.update("INSERT INTO app_users(username,password_hash,user_role) VALUES(?,?,?)", name, "test-only", role);
    }

    private long addAccount(String name) {
        addLogin(name, "CUSTOMER");
        Long id = customers.saveAndFlush(new Customer(name.equals(alice) ? "Alice Demo" : "Bob Demo", name+"@example.test")).getId();
        db.update("UPDATE customers SET user_id=(SELECT user_id FROM app_users WHERE username=?) WHERE customer_id=?",
                name, id);
        return accounts.saveAndFlush(new Account(id)).getId();
    }

    private static final String BASE = "/api/v1/accounts/";

    private org.springframework.test.web.servlet.ResultActions read(String name, String path) throws Exception {
        return mvc.perform(get(path).with(user(name).roles(name.equals(admin) ? "ADMIN" : "CUSTOMER")));
    }

    private long postPayment(String name, String type, String body) throws Exception {
        String key = UUID.randomUUID().toString();
        mvc.perform(post("/api/v1/" + type).with(user(name).roles(name.equals(admin) ? "ADMIN" : "CUSTOMER"))
                .with(csrf()).header("Idempotency-Key",key).contentType("application/json").content(body))
                .andExpect(status().isCreated());
        return db.queryForObject("SELECT payment_id FROM payments WHERE idempotency_key=?",Long.class,key);
    }

    private long deposit() throws Exception {
        return postPayment(admin,"deposits","{\"accountId\":"+a+",\"amount\":500.25}");
    }

    private void activity() throws Exception {
        deposit();
        postPayment(alice,"withdrawals","{\"accountId\":"+a+",\"amount\":100.10}");
        postPayment(alice,"transfers","{\"sourceAccountId\":"+a+",\"destinationAccountId\":"+b+",\"amount\":125.05}");
    }

    @Test
    void summaryUsesOracleProcedureForBothSides() throws Exception {
        activity();
        read(alice,BASE+a+"/summary").andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(275.10))
                .andExpect(jsonPath("$.ledgerBalance").value(275.10))
                .andExpect(jsonPath("$.deposits").value(500.25))
                .andExpect(jsonPath("$.withdrawals").value(100.10))
                .andExpect(jsonPath("$.transfersOut").value(125.05))
                .andExpect(jsonPath("$.paymentCount").value(3))
                .andExpect(jsonPath("$.reconciled").value(true));
        read(admin,BASE+b+"/summary").andExpect(status().isOk())
                .andExpect(jsonPath("$.transfersIn").value(125.05));
    }

    @Test
    void detectMismatchInTemporaryAccount() throws Exception {
        deposit();
        db.update("UPDATE accounts SET balance=balance+1 WHERE account_id=?",a);
        read(admin,BASE+a+"/summary").andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciled").value(false));
    }

    @Test
    void functionReturnsGrossNotNet() throws Exception {
        activity();
        read(alice,BASE+a+"/transaction-total").andExpect(status().isOk())
                .andExpect(jsonPath("$.grossAmount").value(725.40));
        read(alice,BASE+a+"/transaction-total?type=transfer").andExpect(status().isOk())
                .andExpect(jsonPath("$.grossAmount").value(125.05));
    }

    @Test
    void filterKeepsPriorBalance() throws Exception {
        activity();
        read(alice,BASE+a+"/transactions?type=TRANSFER").andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].side").value("DEBIT"))
                .andExpect(jsonPath("$.items[0].runningBalance").value(275.10));
    }

    @Test
    void pagesNewestFirst() throws Exception {
        activity();
        read(admin,BASE+a+"/transactions?page=0&size=2").andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[1].runningBalance").value(400.15))
                .andExpect(jsonPath("$.hasNext").value(true));
        read(admin,BASE+a+"/transactions?page=1&size=2").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("DEPOSIT"))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void midnightBoundaryIsInclusiveOnlyAtStart() throws Exception {
        long id = deposit();
        db.update("""
            UPDATE payments SET created_at=TO_TIMESTAMP_TZ('2027-01-02 00:00:00 +05:30',
            'YYYY-MM-DD HH24:MI:SS TZH:TZM') WHERE payment_id=?
            """,id);
        String day = "?from=2027-01-02&until=2027-01-03";
        read(alice,BASE+a+"/transactions"+day).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        read(alice,BASE+a+"/transaction-total"+day).andExpect(status().isOk())
                .andExpect(jsonPath("$.grossAmount").value(500.25));
        read(alice,BASE+a+"/transactions?until=2027-01-02").andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        read(alice,BASE+a+"/transaction-total?until=2027-01-02").andExpect(status().isOk())
                .andExpect(jsonPath("$.grossAmount").value(0));
    }

    @Test
    void adminTracesPayment() throws Exception {
        long id = deposit();
        read(admin,"/api/v1/ledger?paymentId="+id).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].side").value("CREDIT"))
                .andExpect(jsonPath("$.items[1].side").value("DEBIT"));
        read(admin,"/api/v1/audit?paymentId="+id).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].eventType").value("DEPOSIT_COMPLETED"));
    }

    @Test
    void denyOtherOwnersAndAdminOnlyReports() throws Exception {
        for (String path : new String[]{"/summary","/transactions","/transaction-total"})
            read(bob,BASE+a+path).andExpect(status().isNotFound());
        read(alice,"/api/v1/ledger").andExpect(status().isForbidden());
        read(alice,"/api/v1/audit").andExpect(status().isForbidden());
    }

    @Test
    void invalidFilters() throws Exception {
        for (String filter : new String[]{"page=-1","size=101","type=BAD","from=2027-01-02&until=2027-01-01"})
            read(alice,BASE+a+"/transactions?"+filter).andExpect(status().isBadRequest());
    }

    @Test
    void transferShowsOnlyOtherPartyAndLastFour() throws Exception {
        activity();
        String last = db.queryForObject("SELECT SUBSTR(account_number,-4) FROM accounts WHERE account_id=?",String.class,b);
        read(alice,BASE+a+"/transactions?type=TRANSFER")
                .andExpect(jsonPath("$.items[0].counterpartyName").value("Bob Demo"))
                .andExpect(jsonPath("$.items[0].counterpartyLast4").value(last))
                .andExpect(jsonPath("$.items[0].side").value("DEBIT"));
        read(bob,BASE+b+"/transactions")
                .andExpect(jsonPath("$.items[0].counterpartyName").value("Alice Demo"))
                .andExpect(jsonPath("$.items[0].side").value("CREDIT"));
    }

    @Test
    void cashHasNoCustomerCounterparty() throws Exception {
        deposit();
        read(alice,BASE+a+"/transactions").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("DEPOSIT"))
                .andExpect(jsonPath("$.items[0].counterpartyName").doesNotExist())
                .andExpect(jsonPath("$.items[0].counterpartyLast4").doesNotExist());
    }

    @Test
    void outsiderCannotReadTransferReceiptData() throws Exception {
        activity();
        String outsider = "other-" + UUID.randomUUID();
        addAccount(outsider);
        read(outsider,BASE+a+"/transactions?type=TRANSFER").andExpect(status().isNotFound());
        read(outsider,BASE+b+"/transactions").andExpect(status().isNotFound());
    }

    @Test
    void noHistory() throws Exception {
        read(alice,BASE+a+"/transactions").andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.hasNext").value(false));
        read(alice,BASE+a+"/summary").andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentCount").value(0)).andExpect(jsonPath("$.reconciled").value(true));
    }
}

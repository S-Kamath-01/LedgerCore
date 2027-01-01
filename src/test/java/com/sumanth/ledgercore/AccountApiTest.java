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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class AccountApiTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired CustomerRepository customers;
    @Autowired AccountRepository accounts;
    private MockMvc mvc;
    private static final String URL = "/api/v1/accounts";
    private final String login = "owner-" + UUID.randomUUID();
    private Long customerId;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        customerId = customers.saveAndFlush(new Customer("Test Owner", login + "@example.test")).getId();
    }

    private String body(long id) {
        return "{\"customerId\":" + id + "}";
    }

    @Test
    void openAndReadZeroBalance() throws Exception {
        mvc.perform(post(URL).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(APPLICATION_JSON).content(body(customerId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.accountNumber").isString());
        Long id = jdbc.queryForObject("SELECT account_id FROM accounts WHERE customer_id = ?", Long.class, customerId);
        BigDecimal stored = jdbc.queryForObject("SELECT balance FROM accounts WHERE account_id = ?", BigDecimal.class, id);
        assertEquals(0, BigDecimal.ZERO.compareTo(stored));
        mvc.perform(get(URL + "/" + id).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.customerId").value(customerId.intValue()));
        mvc.perform(get(URL + "/" + id + "/balance").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.balance").isNumber());
    }

    @Test
    void unknownCustomer() throws Exception {
        Long missing = jdbc.queryForObject("SELECT MAX(customer_id)+1 FROM customers", Long.class);
        mvc.perform(post(URL).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(APPLICATION_JSON).content(body(missing))).andExpect(status().isNotFound());
    }

    @Test
    void rejectInvalidCustomerId() throws Exception {
        mvc.perform(post(URL).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(APPLICATION_JSON).content(body(0))).andExpect(status().isBadRequest());
    }

    @Test
    void customerCannotOpenAccount() throws Exception {
        mvc.perform(post(URL).with(user(login).roles("CUSTOMER")).with(csrf())
                .contentType(APPLICATION_JSON).content(body(customerId))).andExpect(status().isForbidden());
    }

    @Test
    void ownerCanReadButAnotherCustomerCannot() throws Exception {
        jdbc.update("INSERT INTO app_users (username,password_hash,user_role) VALUES (?,?,'CUSTOMER')",
                login, "disabled-test-placeholder");
        jdbc.update("UPDATE customers SET user_id=(SELECT user_id FROM app_users WHERE username=?) WHERE customer_id=?",
                login, customerId);
        Long id = accounts.saveAndFlush(new Account(customerId)).getId();
        for (String path : new String[]{URL + "/" + id, URL + "/" + id + "/balance"}) {
            mvc.perform(get(path).with(user(login).roles("CUSTOMER"))).andExpect(status().isOk());
            mvc.perform(get(path).with(user("other").roles("CUSTOMER"))).andExpect(status().isNotFound());
        }
    }

    @Test
    void hideCashAndMissingAccounts() throws Exception {
        Long cash = jdbc.queryForObject("SELECT account_id FROM accounts WHERE account_number='SYSTEM_CASH'", Long.class);
        Long missing = jdbc.queryForObject("SELECT MAX(account_id)+1 FROM accounts", Long.class);
        for (Long id : new Long[]{cash, missing}) {
            mvc.perform(get(URL + "/" + id + "/balance").with(user("admin").roles("ADMIN")))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void csrfRequired() throws Exception {
        mvc.perform(post(URL).with(user("admin").roles("ADMIN"))
                .contentType(APPLICATION_JSON).content(body(customerId))).andExpect(status().isForbidden());
    }
}

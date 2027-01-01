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
class DirectoryApiTest {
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

    @Test
    void adminSearch() throws Exception {
        mvc.perform(get("/api/v1/customers").param("q",login).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].customerId").value(customerId.intValue()));
        mvc.perform(get("/api/v1/overview").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.balance").isNumber());
    }

    @Test
    void ownerOnly() throws Exception {
        jdbc.update("INSERT INTO app_users (username,password_hash,user_role) VALUES (?,?,'CUSTOMER')",
                login, "disabled-test-placeholder");
        jdbc.update("UPDATE customers SET user_id=(SELECT user_id FROM app_users WHERE username=?) WHERE customer_id=?",
                login, customerId);
        Long id = accounts.saveAndFlush(new Account(customerId)).getId();
        accounts.saveAndFlush(new Account(customers.saveAndFlush(new Customer("Another Owner","x"+login+"@example.test")).getId()));
        mvc.perform(get(URL).with(user(login).roles("CUSTOMER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].accountId").value(id.intValue()));
        mvc.perform(get(URL).param("q",id.toString()).with(user("other").roles("CUSTOMER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void adminRoutesForbidden() throws Exception {
        for (String path : new String[]{"customers","overview"})
            mvc.perform(get("/api/v1/"+path).with(user(login).roles("CUSTOMER")))
                    .andExpect(status().isForbidden());
    }

    @Test
    void negativePage() throws Exception {
        mvc.perform(get(URL).param("page","-1").with(user("admin").roles("ADMIN")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void authenticatedDashboard() throws Exception {
        mvc.perform(get("/index.html").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
    }
}

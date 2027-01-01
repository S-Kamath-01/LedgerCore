package com.sumanth.ledgercore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
@WithMockUser(roles = "ADMIN")
class CustomerApiTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    private MockMvc mvc;
    private final String email = UUID.randomUUID() + "@example.test";
    private static final String URL = "/api/v1/customers";

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private String body(String address) {
        return """
                {"fullName":"  Maya Rao  ","email":"%s"}
                """.formatted(address);
    }

    @Test
    void registerAndReadFromOracle() throws Exception {
        mvc.perform(post(URL).with(csrf()).contentType(APPLICATION_JSON).content(body(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").isNumber())
                .andExpect(jsonPath("$.fullName").value("Maya Rao"));
        Long id = jdbc.queryForObject("SELECT customer_id FROM customers WHERE email = ?", Long.class, email);
        mvc.perform(get(URL + "/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void duplicateEmailIgnoresCaseAndSpaces() throws Exception {
        mvc.perform(post(URL).with(csrf()).contentType(APPLICATION_JSON).content(body(email)))
                .andExpect(status().isCreated());
        mvc.perform(post(URL).with(csrf()).contentType(APPLICATION_JSON)
                        .content(body(" " + email.toUpperCase(java.util.Locale.ROOT) + " ")))
                .andExpect(status().isConflict());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM customers WHERE email = ?", Integer.class, email));
    }

    @Test
    void rejectInvalidInput() throws Exception {
        mvc.perform(post(URL).with(csrf()).contentType(APPLICATION_JSON)
                        .content(body("invalid-email"))).andExpect(status().isBadRequest());
        mvc.perform(post(URL).with(csrf()).contentType(APPLICATION_JSON)
                        .content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void missingCustomer() throws Exception {
        Long missing = jdbc.queryForObject("SELECT NVL(MAX(customer_id),0)+1 FROM customers", Long.class);
        mvc.perform(get(URL + "/" + missing)).andExpect(status().isNotFound());
    }

    @Test
    void rejectZeroId() throws Exception {
        mvc.perform(get(URL + "/0")).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void denyCustomerRole() throws Exception {
        mvc.perform(get(URL + "/1")).andExpect(status().isForbidden());
        mvc.perform(post(URL).with(csrf()).contentType(APPLICATION_JSON).content(body(email)))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectMissingCsrfToken() throws Exception {
        mvc.perform(post(URL).contentType(APPLICATION_JSON).content(body(email)))
                .andExpect(status().isForbidden());
    }
}

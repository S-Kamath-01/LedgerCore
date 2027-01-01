package com.sumanth.ledgercore;

import com.sumanth.ledgercore.entity.Account;
import com.sumanth.ledgercore.entity.Customer;
import com.sumanth.ledgercore.repository.AccountRepository;
import com.sumanth.ledgercore.repository.CustomerRepository;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class DatabaseAuthTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired PasswordEncoder encoder;
    @Autowired CustomerRepository customers;
    @Autowired AccountRepository accounts;
    private MockMvc mvc;
    private final String admin = "a-" + UUID.randomUUID();
    private final String owner = "c-" + UUID.randomUUID();
    private final String password = UUID.randomUUID().toString();
    private Long id;
    private static final String ME = "/api/v1/auth/me";

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        db.update("INSERT INTO app_users(username,password_hash,user_role) VALUES(?,?,'ADMIN')",
                admin, encoder.encode(password));
        id = customers.saveAndFlush(new Customer("Test Customer",owner+"@example.test")).getId();
    }

    private MockHttpSession login(String name) throws Exception {
        var result = mvc.perform(post("/login").with(csrf()).param("username",name).param("password",password))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/index.html")).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private String endpoint() { return "/api/v1/customers/" + id + "/login"; }
    private String body() {
        return """
                {"username":"%s","password":"%s"}
                """.formatted(owner,password);
    }

    @Test
    void anonymousApiRequestIsUnauthorized() throws Exception {
        mvc.perform(get(ME).accept(APPLICATION_JSON)).andExpect(status().isUnauthorized());
    }

    @Test
    void adminSessionAndLogout() throws Exception {
        var session = login(admin);
        mvc.perform(get(ME).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(admin)).andExpect(jsonPath("$.roles[0]").value("ROLE_ADMIN"));
        mvc.perform(get("/api/v1/auth/csrf").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());
        mvc.perform(post("/logout").session(session).with(csrf())).andExpect(status().is3xxRedirection());
        assertTrue(session.isInvalid());
    }

    @Test
    void wrongPasswordFails() throws Exception {
        mvc.perform(post("/login").param("username",admin).param("password","incorrect").with(csrf()))
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void disabledUserCannotLogIn() throws Exception {
        db.update("UPDATE app_users SET enabled=0 WHERE username=?",admin);
        mvc.perform(post("/login").param("username",admin).param("password",password).with(csrf()))
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void loginRequiresCsrf() throws Exception {
        mvc.perform(post("/login").param("username",admin).param("password",password))
                .andExpect(status().isForbidden());
    }

    @Test
    void provisionCustomerAndCheckRealRoleAndOwnership() throws Exception {
        var session = login(admin);
        mvc.perform(post(endpoint()).session(session).with(csrf()).contentType(APPLICATION_JSON).content(body()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.password").doesNotExist());
        String hash = db.queryForObject("SELECT password_hash FROM app_users WHERE username=?",String.class,owner);
        assertNotEquals(password,hash);
        assertTrue(encoder.matches(password,hash));
        var customer = login(owner);
        mvc.perform(get(ME).session(customer)).andExpect(jsonPath("$.roles[0]").value("ROLE_CUSTOMER"));
        long account = accounts.saveAndFlush(new Account(id)).getId();
        mvc.perform(get("/api/v1/accounts/"+account+"/balance").session(customer)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/customers/"+id).session(customer)).andExpect(status().isForbidden());
        mvc.perform(post(endpoint()).session(customer).with(csrf()).contentType(APPLICATION_JSON).content(body()))
                .andExpect(status().isForbidden());
    }

    @Test
    void cannotRelinkExistingProfile() throws Exception {
        var session = login(admin);
        mvc.perform(post(endpoint()).session(session).with(csrf()).contentType(APPLICATION_JSON).content(body()))
                .andExpect(status().isCreated());
        mvc.perform(post(endpoint()).session(session).with(csrf()).contentType(APPLICATION_JSON).content(body()))
                .andExpect(status().isConflict());
    }
}

package com.sumanth.ledgercore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class PortalTest {
    @Autowired WebApplicationContext context;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void publicPagesAndArtwork() throws Exception {
        for (String path : new String[]{"/", "/brand.css", "/atrium.svg", "/mark.svg"})
            mvc.perform(get(path)).andExpect(status().isOk());
    }

    @Test
    void loginFormContainsRenderedToken() throws Exception {
        String html = mvc.perform(get("/login")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(html.contains("method=\"post\" action=\"/login\""));
        assertTrue(html.contains("name=\"_csrf\" value=\""));
        assertFalse(html.contains("{{"));
        assertFalse(html.contains("name=\"_csrf\" value=\"\""));
    }

    @Test
    void dashboardRemainsPrivate() throws Exception {
        mvc.perform(get("/index.html").accept("text/html")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/api/v1/accounts").accept("application/json")).andExpect(status().isUnauthorized());
    }

    @Test
    void messagesDoNotEchoQueryParameters() throws Exception {
        String html = mvc.perform(get("/login").param("error","untrusted-value"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(html.contains("Sign-in failed"));
        assertFalse(html.contains("untrusted-value"));
        String logout = mvc.perform(get("/login").param("logout",""))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(logout.contains("You have signed out."));
    }
}

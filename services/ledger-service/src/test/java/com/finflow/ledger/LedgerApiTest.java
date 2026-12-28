package com.finflow.ledger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = "test.context=api")
@Testcontainers
class LedgerApiTest {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    MockMvc mvc;

    final RequestPostProcessor alice = customer(UUID.randomUUID());
    final RequestPostProcessor bob = customer(UUID.randomUUID());
    final RequestPostProcessor admin = jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))
            .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void authorizationRules() throws Exception {
        String a = wallet(alice), b = wallet(bob);
        fund(a);
        mvc.perform(get("/api/v1/wallets/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/wallets/" + a + "/entries").with(bob)).andExpect(status().isNotFound());
        mvc.perform(transfer(a, b, "10").with(bob)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/reconciliation").with(alice)).andExpect(status().isForbidden());
    }

    @Test
    void errorsExplainThemselvesAndHistoryShowsEntries() throws Exception {
        String a = wallet(alice), b = wallet(bob);
        fund(a);
        mvc.perform(transfer(a, b, "500").with(alice))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Insufficient balance"));
        mvc.perform(transfer(a, TransferService.TREASURY.toString(), "10").with(alice))
                .andExpect(status().isBadRequest());
        mvc.perform(transfer(a, b, "10").with(alice)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/wallets/" + a + "/entries").with(alice))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].type").value("DEBIT"));
    }

    @Test
    void reconciliationFindsATamperedBalance() throws Exception {
        String a = wallet(alice);
        fund(a);
        mvc.perform(get("/api/v1/admin/reconciliation").with(admin))
                .andExpect(jsonPath("$.mismatchedWallets", Matchers.not(Matchers.hasItem(a))));
        db.sql("UPDATE wallets SET balance = balance + 1 WHERE id = ?").param(UUID.fromString(a)).update();
        mvc.perform(get("/api/v1/admin/reconciliation").with(admin))
                .andExpect(jsonPath("$.mismatchedWallets", Matchers.hasItem(a)));
    }

    private static RequestPostProcessor customer(UUID id) {
        return jwt().jwt(j -> j.subject(id.toString()));
    }

    private String wallet(RequestPostProcessor user) throws Exception {
        String body = mvc.perform(post("/api/v1/wallets").with(user)).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$[0].id");
    }

    private void fund(String wallet) throws Exception {
        String key = UUID.randomUUID().toString();
        mvc.perform(post("/api/v1/admin/wallets/" + wallet + "/funding").with(admin)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":\"100\",\"referenceId\":\"" + key + "\"}"))
                .andExpect(status().isCreated());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder transfer(
            String from, String to, String amount) {
        String key = UUID.randomUUID().toString();
        return post("/api/v1/transfers").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"senderWalletId":"%s","receiverWalletId":"%s","amount":"%s","currency":"INR","referenceId":"%s"}"""
                        .formatted(from, to, amount, key));
    }
}

package com.finflow.cases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
@Testcontainers
class CaseFlowTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired RiskListener listener;
    @Autowired JdbcClient db;
    @Autowired WebApplicationContext context;

    @Test
    void replaysOpenOneCaseThatIsDecidedOnce() throws Exception {
        String json = "{\"transferId\":\"%s\",\"senderWalletId\":\"%s\",\"score\":50,\"flagged\":true,\"reasons\":\"HIGH_VELOCITY\"}"
                .formatted(UUID.randomUUID(), UUID.randomUUID());
        String event = UUID.randomUUID().toString();
        deliver(event, json);
        deliver(event, json);
        deliver(UUID.randomUUID().toString(), json); // same transfer under a new event ID
        assertEquals(1, db.sql("SELECT count(*) FROM cases").query(Integer.class).single());

        UUID id = db.sql("SELECT id FROM cases").query(UUID.class).single();
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        mvc.perform(get("/api/v1/cases").with(jwt())).andExpect(status().isForbidden());
        var decision = post("/api/v1/cases/" + id + "/decision").with(admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"DISMISSED\",\"note\":\"test\"}");
        mvc.perform(decision).andExpect(status().isOk());
        mvc.perform(decision).andExpect(status().isConflict());
    }

    private void deliver(String eventId, String json) {
        var record = new ConsumerRecord<>(RiskListener.TOPIC, 0, 0L, "k", json);
        record.headers().add("id", eventId.getBytes());
        listener.on(record);
    }
}

package com.finflow.ledger;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Testcontainers
class TransferConcurrencyTest {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired TransferService service;
    @Autowired JdbcClient db;

    record User(UUID id, UUID wallet) {}

    @Test
    void oppositeDirectionsDoNotDeadlock() throws Exception {
        User a = user("1000"), b = user("1000");
        var tasks = new ArrayList<Callable<Object>>();
        for (int i = 0; i < 50; i++) {
            tasks.add(() -> send(a, b, "10", UUID.randomUUID().toString()));
            tasks.add(() -> send(b, a, "10", UUID.randomUUID().toString()));
        }
        assertEquals(0, run(tasks));
        assertBalance(a, "1000");
        assertBalance(b, "1000");
    }

    @Test
    void concurrentTransfersCannotOverspend() throws Exception {
        User a = user("100"), b = user("0");
        var tasks = new ArrayList<Callable<Object>>();
        for (int i = 0; i < 30; i++) tasks.add(() -> send(a, b, "10", UUID.randomUUID().toString()));
        assertEquals(20, run(tasks)); // 10 succeed, 20 are refused
        assertBalance(a, "0");
        assertBalance(b, "100");
    }

    @Test
    void sameKeyMovesMoneyOnce() throws Exception {
        User a = user("100"), b = user("0");
        var tasks = new ArrayList<Callable<Object>>();
        for (int i = 0; i < 20; i++) tasks.add(() -> send(a, b, amount(), "same-key"));
        assertEquals(0, run(tasks));
        assertBalance(a, "90");
        assertThrows(Exception.class, () -> send(a, b, "20", "same-key"));
    }

    private static String amount() {
        return Math.random() < 0.5 ? "10" : "10.00";
    }

    private Object send(User from, User to, String amount, String key) {
        var command = new TransferService.Command(from.wallet(), to.wallet(), new BigDecimal(amount), "INR", key);
        return service.transfer(from.id(), key, command, false);
    }

    private User user(String balance) {
        UUID id = UUID.randomUUID();
        UUID wallet = db.sql("INSERT INTO wallets (owner_id, currency, balance) VALUES (?, 'INR', ?) RETURNING id")
                .params(id, new BigDecimal(balance)).query(UUID.class).single();
        return new User(id, wallet);
    }

    private int run(ArrayList<Callable<Object>> tasks) throws Exception {
        int failures = 0;
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (var future : pool.invokeAll(tasks)) {
                try {
                    future.get();
                } catch (java.util.concurrent.ExecutionException e) {
                    failures++;
                }
            }
        }
        return failures;
    }

    private void assertBalance(User u, String expected) {
        BigDecimal actual = db.sql("SELECT balance FROM wallets WHERE id = ?").param(u.wallet())
                .query(BigDecimal.class).single();
        assertEquals(0, actual.compareTo(new BigDecimal(expected)), () -> "balance was " + actual);
    }
}

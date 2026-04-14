package com.reconciliation.engine.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconciliation.engine.domain.model.Account;
import com.reconciliation.engine.domain.model.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises the public HTTP surface without Kafka/Redis: controllers → command service →
 * event store. Read-model-backed endpoints are covered by the Phase 3 projector tests;
 * here we focus on the temporal endpoint, idempotency filter, and validation wiring.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=" +
                "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration"
})
@AutoConfigureMockMvc
@WithMockUser(username = "demo")
@Import(AccountApiIT.PostgresOnlyConfig.class)
class AccountApiIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresOnlyConfig {
        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgresContainer() {
            return new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AccountRepository accountRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM idempotency_keys");
        jdbcTemplate.update("DELETE FROM outbox");
        jdbcTemplate.update("DELETE FROM event_store");
        jdbcTemplate.update("DELETE FROM snapshots");
    }

    @Test
    void openAccountReturns201WithAccountId() throws Exception {
        mvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerId":"u1","ownerName":"Alice","currency":"USD"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountId").exists());
    }

    @Test
    void openAccountRejectsInvalidCurrency() throws Exception {
        mvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerId":"u1","ownerName":"Alice","currency":"DOLLAR"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void depositThenTemporalStateReturnsBalanceAtPointInTime() throws Exception {
        String accountId = createAccount();

        // First deposit
        Instant beforeSecondDeposit = Instant.now();
        mvc.perform(post("/api/accounts/" + accountId + "/deposit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":100.00,"description":"first"}"""))
                .andExpect(status().isAccepted());

        // Small sleep so the second deposit lands after beforeSecondDeposit
        Thread.sleep(20);
        Instant cutoff = Instant.now();
        Thread.sleep(20);

        // Second deposit
        mvc.perform(post("/api/accounts/" + accountId + "/deposit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":50.00,"description":"second"}"""))
                .andExpect(status().isAccepted());

        // Aggregate "now" should show 150
        Account now = accountRepository.getById(accountId);
        assertThat(now.getBalance().amount()).isEqualByComparingTo("150.00");

        // Temporal query at the cutoff should show only the first deposit
        MvcResult result = mvc.perform(get("/api/accounts/" + accountId + "/state")
                        .param("at", cutoff.toString()))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(new BigDecimal(body.get("balance").asText())).isEqualByComparingTo("100.00");
    }

    @Test
    void idempotencyKeyReplaysCachedResponse() throws Exception {
        // First call: POST /api/accounts with an idempotency key returns a specific accountId
        MvcResult first = mvc.perform(post("/api/accounts")
                        .header("Idempotency-Key", "test-key-abc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerId":"u1","ownerName":"Alice","currency":"USD"}"""))
                .andExpect(status().isCreated())
                .andReturn();
        String firstBody = first.getResponse().getContentAsString();
        String firstAccountId = objectMapper.readTree(firstBody).get("accountId").asText();

        // Second call with the same idempotency key: should return the exact same accountId
        // without creating a new account
        MvcResult second = mvc.perform(post("/api/accounts")
                        .header("Idempotency-Key", "test-key-abc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerId":"different","ownerName":"Ignored","currency":"USD"}"""))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn();
        String secondBody = second.getResponse().getContentAsString();
        String secondAccountId = objectMapper.readTree(secondBody).get("accountId").asText();

        assertThat(secondAccountId).isEqualTo(firstAccountId);

        // Only ONE AccountOpened event should exist
        Long eventCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM event_store WHERE event_type = 'AccountOpened'",
                Long.class);
        assertThat(eventCount).isEqualTo(1);
    }

    private String createAccount() throws Exception {
        MvcResult result = mvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ownerId":"u1","ownerName":"Alice","currency":"USD"}"""))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("accountId").asText();
    }
}

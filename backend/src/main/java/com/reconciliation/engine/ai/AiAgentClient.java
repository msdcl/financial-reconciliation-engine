package com.reconciliation.engine.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.reconciliation.engine.reconciliation.Discrepancy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * HTTP client for the Python AI-agent microservice.
 *
 * <p>Called asynchronously after a reconciliation run completes so that
 * discrepancies are auto-classified without blocking the API response.
 */
@Component
public class AiAgentClient {

    private static final Logger log = LoggerFactory.getLogger(AiAgentClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Value("${app.ai-agent.base-url:}")
    private String baseUrl;

    @Value("${app.ai-agent.enabled:false}")
    private boolean enabled;

    /**
     * Fire-and-forget: sends discrepancies to the AI agent for classification.
     * Swallows all errors so reconciliation always succeeds regardless of agent availability.
     */
    public void classifyAsync(List<Discrepancy> discrepancies) {
        if (!enabled || baseUrl.isBlank() || discrepancies.isEmpty()) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                List<Map<String, Object>> payload = discrepancies.stream()
                        .map(this::toPayload)
                        .toList();
                String body = MAPPER.writeValueAsString(Map.of("discrepancies", payload));

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/api/ai/analyze"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .timeout(Duration.ofSeconds(30))
                        .build();

                HttpResponse<String> response = http.send(request,
                        HttpResponse.BodyHandlers.ofString());

                if (response.statusCode() == 200) {
                    log.info("ai_agent_classified discrepancies={}", discrepancies.size());
                } else {
                    log.warn("ai_agent_non_200 status={} body={}",
                            response.statusCode(), response.body());
                }
            } catch (Exception e) {
                log.warn("ai_agent_unavailable error={}", e.getMessage());
            }
        });
    }

    private Map<String, Object> toPayload(Discrepancy d) {
        return Map.of(
                "discrepancy_id", d.discrepancyId().toString(),
                "run_id", d.runId().toString(),
                "type", d.type().name(),
                "account_id", d.accountId() != null ? d.accountId() : "",
                "internal_txn_id", d.internalTxnId() != null ? d.internalTxnId().toString() : "",
                "external_stmt_id", d.externalStmtId() != null ? d.externalStmtId().toString() : "",
                "amount_diff", d.amountDiff() != null ? d.amountDiff().doubleValue() : 0.0,
                "details_json", d.detailsJson() != null ? d.detailsJson() : "{}"
        );
    }
}

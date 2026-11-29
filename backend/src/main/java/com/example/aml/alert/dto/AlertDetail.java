package com.example.aml.alert.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;

public record AlertDetail(AlertSummary alert, String hitKey, String explanation, String closedReason,
        List<TransactionItem> transactions, List<HistoryItem> history, Evidence evidence) {
    public record Evidence(String ruleName, Instant detectedAt, String scope, BigDecimal metric,
            BigDecimal threshold, JsonNode parameters, Instant windowStart, Instant windowEnd,
            boolean complete) {}
    public record TransactionItem(UUID id, String transactionNo, BigDecimal amount, String currency,
            String direction, Instant transactionTime) {
    }

    public record HistoryItem(UUID id, String fromStatus, String toStatus, UUID operatorId,
            String operatorUsername, String comment, Instant createdAt) {
    }
}

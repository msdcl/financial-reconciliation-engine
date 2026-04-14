package com.reconciliation.engine.api.dto;

import java.util.UUID;

public record TransferResponse(
        String transferId,
        UUID sagaId,
        String status,
        String error
) {
}

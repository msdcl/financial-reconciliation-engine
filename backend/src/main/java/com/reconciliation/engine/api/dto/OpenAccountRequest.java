package com.reconciliation.engine.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record OpenAccountRequest(
        @NotBlank String ownerId,
        @NotBlank String ownerName,
        @NotBlank @Size(min = 3, max = 3) String currency
) {
}

package com.txrisk.web.dto;

import java.math.BigDecimal;
import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "A transaction to score in real time")
public record ScoreRequest(
        @NotBlank @Size(max = 32) @Pattern(regexp = "[A-Za-z0-9_\\-]+") @Schema(example = "ACC-DEMO-0001")
        String accountId,
        @NotBlank @Size(max = 32) @Pattern(regexp = "[A-Za-z0-9_\\-]+") @Schema(example = "M-00042")
        String merchantId,
        @NotBlank @Size(max = 32) @Pattern(regexp = "[A-Za-z_]+") @Schema(example = "GROCERY")
        String merchantCategory,
        @NotNull @DecimalMin(value = "0.01") @DecimalMax(value = "999999999.99") @Schema(example = "84.20")
        BigDecimal amount,
        @NotBlank @Pattern(regexp = "[A-Za-z]{3}") @Schema(example = "USD")
        String currency,
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") @Schema(example = "40.7128")
        Double latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") @Schema(example = "-74.0060")
        Double longitude,
        @NotBlank @Pattern(regexp = "[A-Za-z]{2}") @Schema(example = "US")
        String countryCode,
        @Size(max = 45) @Schema(example = "203.0.113.10")
        String ipAddress,
        @Size(max = 64) @Schema(example = "dev-7f3a")
        String deviceId,
        @Schema(description = "Event time; defaults to now. Useful for replaying historical streams.")
        Instant createdAt) {
}

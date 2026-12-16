package com.txrisk.web.dto;

import java.util.Map;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record RuleUpdateRequest(
        Boolean enabled,
        @Min(0) @Max(100) Integer weight,
        Map<String, Object> thresholds) {
}

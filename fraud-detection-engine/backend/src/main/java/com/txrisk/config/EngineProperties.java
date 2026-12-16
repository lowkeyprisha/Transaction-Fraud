package com.txrisk.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "fraud-engine")
public record EngineProperties(
        @DefaultValue("1") int nodeId,
        @DefaultValue("http://localhost:[*]") List<String> corsAllowedOrigins,
        @DefaultValue State state,
        @DefaultValue Benchmark benchmark) {

    public record State(
            @DefaultValue("500000") long maxAccounts,
            @DefaultValue("6h") Duration accountIdleExpiry,
            @DefaultValue("2000000") long duplicateFingerprintCapacity,
            @DefaultValue("50") int historyWindowSize,
            @DefaultValue("30m") Duration maxLookback) {
    }

    public record Benchmark(
            @DefaultValue("100000") int defaultCount,
            @DefaultValue("1000000") int maxCount,
            @DefaultValue("2000") int chunkSize,
            @DefaultValue("2000") int accountCount,
            @DefaultValue("0.04") double fraudRatio,
            @DefaultValue("50") int latencyProbeQueries,
            @DefaultValue("40000") long slaElapsedMs,
            @DefaultValue("80") double slaP95Ms) {
    }
}

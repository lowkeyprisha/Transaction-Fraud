package com.txrisk.domain;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;

/** Live-tunable configuration of one fraud rule (enabled flag, weight, thresholds). */
@Entity
@Table(name = "rule_configs")
public class RuleConfig {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<LinkedHashMap<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    @Id
    @Column(name = "rule_name", nullable = false, length = 64)
    private String ruleName;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "weight", nullable = false)
    private int weight;

    @Column(name = "threshold_json", nullable = false)
    private String thresholdJson;

    @Column(name = "description", nullable = false, length = 512)
    private String description;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Transient
    private Map<String, Object> parsedThresholds;

    protected RuleConfig() {
    }

    public RuleConfig(String ruleName, boolean enabled, int weight, Map<String, Object> thresholds,
                      String description, Instant updatedAt) {
        this.ruleName = ruleName;
        this.enabled = enabled;
        this.weight = weight;
        this.thresholdJson = toJson(thresholds);
        this.description = description;
        this.updatedAt = updatedAt;
    }

    public static RuleConfig of(String ruleName, boolean enabled, int weight, Map<String, Object> thresholds) {
        return new RuleConfig(ruleName, enabled, weight, thresholds, ruleName, Instant.now());
    }

    /** Detached, fully-parsed copy that is safe to share between scoring threads. */
    public RuleConfig snapshot() {
        RuleConfig copy = new RuleConfig();
        copy.ruleName = ruleName;
        copy.enabled = enabled;
        copy.weight = weight;
        copy.thresholdJson = thresholdJson;
        copy.description = description;
        copy.updatedAt = updatedAt;
        copy.version = version;
        copy.parsedThresholds = Collections.unmodifiableMap(parse(thresholdJson));
        return copy;
    }

    public void update(boolean enabled, int weight, Map<String, Object> thresholds) {
        this.enabled = enabled;
        this.weight = weight;
        this.thresholdJson = toJson(thresholds);
        this.parsedThresholds = null;
        this.updatedAt = Instant.now();
    }

    public Map<String, Object> thresholds() {
        Map<String, Object> parsed = parsedThresholds;
        if (parsed == null) {
            parsed = Collections.unmodifiableMap(parse(thresholdJson));
            parsedThresholds = parsed;
        }
        return parsed;
    }

    public double threshold(String key, double defaultValue) {
        Object value = thresholds().get(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Double.parseDouble(text.trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    public String thresholdText(String key, String defaultValue) {
        Object value = thresholds().get(key);
        return value == null ? defaultValue : String.valueOf(value);
    }

    private static Map<String, Object> parse(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            return JSON.readValue(json, MAP_TYPE);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid threshold JSON: " + json, e);
        }
    }

    private static String toJson(Map<String, Object> thresholds) {
        try {
            return JSON.writeValueAsString(thresholds == null ? Map.of() : thresholds);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Thresholds are not serialisable", e);
        }
    }

    public String getRuleName() {
        return ruleName;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getWeight() {
        return weight;
    }

    public String getThresholdJson() {
        return thresholdJson;
    }

    public String getDescription() {
        return description;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}

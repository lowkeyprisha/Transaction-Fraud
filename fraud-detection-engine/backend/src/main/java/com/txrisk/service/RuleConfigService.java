package com.txrisk.service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.txrisk.domain.RuleConfig;
import com.txrisk.engine.FraudRule;
import com.txrisk.engine.RuleConfigProvider;
import com.txrisk.repository.RuleConfigRepository;
import com.txrisk.web.ApiException;

import jakarta.annotation.PostConstruct;

/**
 * Persists rule configuration in MySQL and serves immutable in-memory snapshots to the scoring hot
 * path. An update is committed first and then swapped into the snapshot map, so the very next
 * transaction is scored with the new weights and thresholds.
 */
@Service
public class RuleConfigService implements RuleConfigProvider {

    private static final Logger log = LoggerFactory.getLogger(RuleConfigService.class);

    private final RuleConfigRepository repository;
    private final List<FraudRule> rules;
    private final TransactionTemplate tx;
    private final Map<String, RuleConfig> snapshots = new ConcurrentHashMap<>();

    public RuleConfigService(RuleConfigRepository repository, List<FraudRule> rules,
                             PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.rules = List.copyOf(rules);
        this.tx = new TransactionTemplate(transactionManager);
    }

    @PostConstruct
    public void bootstrap() {
        tx.executeWithoutResult(status -> {
            for (FraudRule rule : rules) {
                if (!repository.existsById(rule.name())) {
                    repository.save(new RuleConfig(rule.name(), true, rule.defaultWeight(), rule.defaultThresholds(),
                            rule.description(), Instant.now()));
                    log.info("Seeded default configuration for rule {}", rule.name());
                }
            }
        });
        reload();
    }

    public void reload() {
        for (RuleConfig config : repository.findAll()) {
            snapshots.put(config.getRuleName(), config.snapshot());
        }
    }

    @Override
    public RuleConfig get(String ruleName) {
        return snapshots.get(ruleName);
    }

    /** Current configuration of every rule, in engine evaluation order. */
    public List<RuleView> list() {
        return rules.stream().map(rule -> toView(rule, snapshots.get(rule.name()))).toList();
    }

    public RuleView update(String ruleName, Boolean enabled, Integer weight, Map<String, Object> thresholds) {
        FraudRule rule = rules.stream().filter(r -> r.name().equalsIgnoreCase(ruleName)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Unknown rule: " + ruleName));
        if (weight != null && (weight < 0 || weight > 100)) {
            throw ApiException.badRequest("weight must be between 0 and 100");
        }
        RuleConfig saved = tx.execute(status -> {
            RuleConfig entity = repository.findById(rule.name())
                    .orElseThrow(() -> ApiException.notFound("Unknown rule: " + ruleName));
            Map<String, Object> merged = mergeThresholds(rule, entity.thresholds(), thresholds);
            entity.update(enabled != null ? enabled : entity.isEnabled(),
                    weight != null ? weight : entity.getWeight(), merged);
            return repository.saveAndFlush(entity).snapshot();
        });
        snapshots.put(rule.name(), saved);
        log.info("Rule {} updated: enabled={} weight={} thresholds={}", rule.name(), saved.isEnabled(),
                saved.getWeight(), saved.getThresholdJson());
        return toView(rule, saved);
    }

    private static Map<String, Object> mergeThresholds(FraudRule rule, Map<String, Object> current,
                                                       Map<String, Object> changes) {
        Map<String, Object> merged = new LinkedHashMap<>(rule.defaultThresholds());
        merged.putAll(current);
        if (changes == null) {
            return merged;
        }
        Map<String, Object> defaults = rule.defaultThresholds();
        for (Map.Entry<String, Object> change : changes.entrySet()) {
            String key = change.getKey();
            if (!defaults.containsKey(key)) {
                throw ApiException.badRequest("Unknown threshold '" + key + "' for rule " + rule.name()
                        + ". Allowed: " + defaults.keySet());
            }
            Object value = change.getValue();
            if (defaults.get(key) instanceof Number) {
                double number;
                if (value instanceof Number n) {
                    number = n.doubleValue();
                } else {
                    try {
                        number = Double.parseDouble(String.valueOf(value).trim());
                    } catch (NumberFormatException e) {
                        throw ApiException.badRequest("Threshold '" + key + "' must be numeric");
                    }
                }
                if (number < 0 || Double.isNaN(number) || Double.isInfinite(number)) {
                    throw ApiException.badRequest("Threshold '" + key + "' must be a non-negative number");
                }
                validateRange(rule.name(), key, number);
                merged.put(key, number == Math.rint(number) ? (Object) (long) number : number);
            } else {
                merged.put(key, value == null ? "" : String.valueOf(value).trim());
            }
        }
        return merged;
    }

    private static void validateRange(String rule, String key, double value) {
        boolean invalid = switch (key) {
            case "windowSeconds" -> value < 1 || value > 1800; // bounded by the state look-back (30 min)
            case "maxTransactions" -> value < 1 || value > 1000;
            case "nightStartHour", "nightEndHour" -> value > 23;
            case "multiplier" -> value < 1;
            case "minHistory" -> value > 50; // bounded by the rolling history window
            case "maxSpeedKmh" -> value < 1;
            default -> false;
        };
        if (invalid) {
            throw ApiException.badRequest("Threshold '" + key + "' is out of range for rule " + rule);
        }
    }

    private static RuleView toView(FraudRule rule, RuleConfig config) {
        if (config == null) {
            return new RuleView(rule.name(), rule.displayName(), rule.description(), false, rule.defaultWeight(),
                    rule.defaultThresholds(), rule.defaultWeight(), rule.defaultThresholds(), null, 0);
        }
        return new RuleView(rule.name(), rule.displayName(), rule.description(), config.isEnabled(),
                config.getWeight(), config.thresholds(), rule.defaultWeight(), rule.defaultThresholds(),
                config.getUpdatedAt(), config.getVersion());
    }

    public record RuleView(
            String ruleName,
            String displayName,
            String description,
            boolean enabled,
            int weight,
            Map<String, Object> thresholds,
            int defaultWeight,
            Map<String, Object> defaultThresholds,
            Instant updatedAt,
            long version) {
    }
}

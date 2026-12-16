package com.txrisk.domain;

import java.math.BigDecimal;
import java.time.Instant;

import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * A scored payment transaction. The ID is application-assigned (TSID), never IDENTITY, so that
 * Hibernate can batch INSERTs on MySQL.
 */
@Entity
@Table(name = "transactions")
public class Transaction implements Persistable<Long> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "account_id", nullable = false, length = 32)
    private String accountId;

    @Column(name = "merchant_id", nullable = false, length = 32)
    private String merchantId;

    @Column(name = "merchant_category", nullable = false, length = 32)
    private String merchantCategory;

    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "latitude", nullable = false)
    private double latitude;

    @Column(name = "longitude", nullable = false)
    private double longitude;

    @Column(name = "country_code", nullable = false, length = 2)
    private String countryCode;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "device_id", length = 64)
    private String deviceId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "risk_score", nullable = false)
    private int riskScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 8)
    private Decision decision;

    @Column(name = "is_flagged", nullable = false)
    private boolean flagged;

    @Column(name = "triggered_rules", nullable = false, length = 255)
    private String triggeredRules = "";

    @Transient
    private boolean isNew = true;

    protected Transaction() {
    }

    public Transaction(Long id, String accountId, String merchantId, String merchantCategory, BigDecimal amount,
                       String currency, double latitude, double longitude, String countryCode, String ipAddress,
                       String deviceId, Instant createdAt) {
        this.id = id;
        this.accountId = accountId;
        this.merchantId = merchantId;
        this.merchantCategory = merchantCategory;
        this.amount = amount;
        this.currency = currency;
        this.latitude = latitude;
        this.longitude = longitude;
        this.countryCode = countryCode;
        this.ipAddress = ipAddress;
        this.deviceId = deviceId;
        this.createdAt = createdAt;
    }

    /** Applies the engine's verdict; called exactly once before the row is persisted. */
    public void applyScore(int riskScore, Decision decision, String triggeredRules) {
        this.riskScore = riskScore;
        this.decision = decision;
        this.flagged = decision.isFlagged();
        this.triggeredRules = triggeredRules == null ? "" : triggeredRules;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public String getAccountId() {
        return accountId;
    }

    public String getMerchantId() {
        return merchantId;
    }

    public String getMerchantCategory() {
        return merchantCategory;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public double getLatitude() {
        return latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public int getRiskScore() {
        return riskScore;
    }

    public Decision getDecision() {
        return decision;
    }

    public boolean isFlagged() {
        return flagged;
    }

    public String getTriggeredRules() {
        return triggeredRules;
    }
}

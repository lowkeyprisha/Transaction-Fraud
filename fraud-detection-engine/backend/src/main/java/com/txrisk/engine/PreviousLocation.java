package com.txrisk.engine;

import java.time.Instant;

/** The last trusted (non-blocked) location observed for an account. */
public record PreviousLocation(Instant at, double latitude, double longitude, String countryCode) {
}

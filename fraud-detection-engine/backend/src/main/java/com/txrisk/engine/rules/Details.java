package com.txrisk.engine.rules;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Small helper for building ordered, JSON-friendly evidence maps. */
final class Details {

    private Details() {
    }

    static Map<String, Object> of(Object... keyValues) {
        if (keyValues.length % 2 != 0) {
            throw new IllegalArgumentException("keyValues must be pairs");
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            Object value = keyValues[i + 1];
            if (value instanceof Double d) {
                value = round(d);
            }
            map.put((String) keyValues[i], value);
        }
        return Collections.unmodifiableMap(map);
    }

    static double round(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0;
        }
        return Math.round(value * 100.0) / 100.0;
    }

    /**
     * Formats an amount in the transaction's own currency ("$129.99", "€38.50", "SGD 129.99"). The engine applies
     * thresholds to the raw amount without FX conversion, so limits are expressed in the same currency.
     */
    static String money(double value, String currencyCode) {
        String symbol = currencyCode == null ? "" : currencyCode;
        try {
            symbol = java.util.Currency.getInstance(currencyCode).getSymbol(java.util.Locale.US);
        } catch (RuntimeException unknownCurrency) {
            // keep the ISO code as given
        }
        String number = String.format(java.util.Locale.US, "%,.2f", value);
        return symbol.length() == 1 ? symbol + number : (symbol + " " + number).trim();
    }
}

package com.txrisk.web.dto;

import java.util.List;

public record AuditPage(
        List<AuditEntryView> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        String headHash,
        double queryTimeMs) {
}

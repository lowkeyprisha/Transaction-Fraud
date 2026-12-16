package com.txrisk.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.txrisk.audit.AuditVerificationResult;
import com.txrisk.service.AuditQueryService;
import com.txrisk.web.dto.AuditPage;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Read-only by design: the ledger has no update or delete endpoints. */
@RestController
@RequestMapping("/api/v1/audit")
@Tag(name = "Audit Ledger", description = "Append-only SHA-256 hash-chained decision ledger (read-only API)")
public class AuditController {

    private final AuditQueryService service;

    public AuditController(AuditQueryService service) {
        this.service = service;
    }

    @GetMapping("/logs")
    @Operation(summary = "Paginated ledger, newest first")
    public AuditPage logs(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return service.page(page, size);
    }

    @GetMapping("/verify")
    @Operation(summary = "Re-compute every SHA-256 link of the chain and report the first inconsistency")
    public AuditVerificationResult verify() {
        return service.verify();
    }
}

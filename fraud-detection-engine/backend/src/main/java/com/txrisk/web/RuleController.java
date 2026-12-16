package com.txrisk.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.txrisk.service.RuleConfigService;
import com.txrisk.web.dto.RuleUpdateRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/rules")
@Tag(name = "Rules", description = "Live rule configuration (weights, thresholds, enabled flags)")
public class RuleController {

    private final RuleConfigService service;

    public RuleController(RuleConfigService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "All rules with their live configuration and defaults")
    public List<RuleConfigService.RuleView> list() {
        return service.list();
    }

    @PutMapping("/{ruleName}")
    @Operation(summary = "Update a rule; takes effect for the very next scored transaction",
            description = "Partial update: omitted fields keep their value. Threshold keys must be ones the rule defines.")
    public RuleConfigService.RuleView update(@PathVariable String ruleName,
                                             @Valid @RequestBody RuleUpdateRequest request) {
        return service.update(ruleName, request.enabled(), request.weight(), request.thresholds());
    }
}

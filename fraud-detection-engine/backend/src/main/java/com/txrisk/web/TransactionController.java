package com.txrisk.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.txrisk.domain.Decision;
import com.txrisk.query.FlaggedFilter;
import com.txrisk.query.FlaggedPage;
import com.txrisk.service.TransactionService;
import com.txrisk.web.dto.ScoreRequest;
import com.txrisk.web.dto.ScoreResponse;
import com.txrisk.web.dto.TransactionDetail;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/transactions")
@Tag(name = "Transactions", description = "Real-time scoring and indexed flagged-transaction queries")
public class TransactionController {

    private final TransactionService service;

    public TransactionController(TransactionService service) {
        this.service = service;
    }

    @PostMapping("/score")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Score and persist a transaction in real time",
            description = "Returns the decision, 0-100 score, per-rule breakdown and the audit-ledger hash link.")
    public ScoreResponse score(@Valid @RequestBody ScoreRequest request) {
        return service.score(request);
    }

    @GetMapping("/flagged")
    @Operation(summary = "Paginated flagged-transaction queue (index-backed)",
            description = "Filters: decision (REVIEW|BLOCK), minScore, rule, accountId, search (tx id, account or "
                    + "merchant prefix). The response includes the measured MySQL query time.")
    public FlaggedPage flagged(
            @RequestParam(required = false) Decision decision,
            @RequestParam(required = false) Integer minScore,
            @RequestParam(required = false) String rule,
            @RequestParam(required = false) String accountId,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "RECENT") FlaggedFilter.Sort sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "false") boolean explain) {
        if (decision == Decision.APPROVE) {
            throw ApiException.badRequest("The flagged queue only contains REVIEW and BLOCK decisions");
        }
        if (minScore != null && (minScore < 0 || minScore > 100)) {
            throw ApiException.badRequest("minScore must be between 0 and 100");
        }
        return service.flagged(new FlaggedFilter(decision, minScore, rule, accountId, search, sort, page, size),
                explain);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Transaction details with rule breakdown and its audit-ledger entry")
    public TransactionDetail detail(@PathVariable String id) {
        return service.detail(id);
    }
}

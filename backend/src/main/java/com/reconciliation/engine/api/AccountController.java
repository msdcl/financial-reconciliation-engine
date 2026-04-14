package com.reconciliation.engine.api;

import com.reconciliation.engine.api.command.AccountCommandService;
import com.reconciliation.engine.api.dto.AccountResponse;
import com.reconciliation.engine.api.dto.AmountRequest;
import com.reconciliation.engine.api.dto.OpenAccountRequest;
import com.reconciliation.engine.api.dto.TransactionResponse;
import com.reconciliation.engine.eventsourcing.TemporalQueryService;
import com.reconciliation.engine.readmodel.AccountBalanceRepository;
import com.reconciliation.engine.readmodel.TransactionHistoryRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountCommandService commandService;
    private final AccountBalanceRepository balanceRepository;
    private final TransactionHistoryRepository historyRepository;
    private final TemporalQueryService temporalQueryService;

    public AccountController(AccountCommandService commandService,
                             AccountBalanceRepository balanceRepository,
                             TransactionHistoryRepository historyRepository,
                             TemporalQueryService temporalQueryService) {
        this.commandService = commandService;
        this.balanceRepository = balanceRepository;
        this.historyRepository = historyRepository;
        this.temporalQueryService = temporalQueryService;
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> openAccount(@Valid @RequestBody OpenAccountRequest request) {
        String accountId = commandService.openAccount(request.ownerId(), request.ownerName(), request.currency());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("accountId", accountId));
    }

    @GetMapping
    public List<AccountResponse> listAccounts() {
        return balanceRepository.findAll().stream()
                .map(AccountResponse::fromView)
                .toList();
    }

    @GetMapping("/{accountId}")
    public ResponseEntity<AccountResponse> getAccount(@PathVariable String accountId) {
        return balanceRepository.findById(accountId)
                .map(AccountResponse::fromView)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{accountId}/deposit")
    public ResponseEntity<Void> deposit(@PathVariable String accountId,
                                        @Valid @RequestBody AmountRequest request,
                                        @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        commandService.deposit(accountId, request.amount(), request.description(), key);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/{accountId}/withdraw")
    public ResponseEntity<Void> withdraw(@PathVariable String accountId,
                                         @Valid @RequestBody AmountRequest request,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        commandService.withdraw(accountId, request.amount(), request.description(), key);
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/{accountId}/transactions")
    public List<TransactionResponse> transactions(@PathVariable String accountId,
                                                  @RequestParam(defaultValue = "50") int limit,
                                                  @RequestParam(defaultValue = "0") int offset) {
        return historyRepository.findByAccount(accountId, limit, offset).stream()
                .map(TransactionResponse::from)
                .toList();
    }

    @GetMapping("/{accountId}/state")
    public ResponseEntity<AccountResponse> stateAt(@PathVariable String accountId,
                                                   @RequestParam("at") Instant at) {
        return temporalQueryService.accountAt(accountId, at)
                .map(a -> AccountResponse.fromAggregate(a, at))
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}

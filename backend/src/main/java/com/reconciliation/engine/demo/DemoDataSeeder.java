package com.reconciliation.engine.demo;

import com.reconciliation.engine.api.command.AccountCommandService;
import com.reconciliation.engine.readmodel.AccountBalanceRepository;
import com.reconciliation.engine.readmodel.AccountBalanceView;
import com.reconciliation.engine.reconciliation.ExternalStatement;
import com.reconciliation.engine.reconciliation.ExternalStatementRepository;
import com.reconciliation.engine.saga.SagaOrchestrator;
import com.reconciliation.engine.saga.SagaResult;
import com.reconciliation.engine.saga.transfer.TransferSagaContext;
import com.reconciliation.engine.saga.transfer.TransferSagaDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One-shot demo seeder. Opens three accounts, funds them, runs a successful transfer saga,
 * and drops a couple of external statements — enough to give a fresh checkout something
 * interesting to look at.
 *
 * <p>Gated on {@code app.demo.seed-on-start=true} so production deployments don't run it.
 * Idempotent: it checks the read model first and exits early if accounts already exist.
 * Ordered late so the read-model projection consumer has a chance to apply events before
 * the seeder inspects {@code account_balances}.
 */
@Component
@ConditionalOnProperty(prefix = "app.demo", name = "seed-on-start", havingValue = "true")
@Order(100)
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final AccountCommandService commandService;
    private final AccountBalanceRepository balanceRepository;
    private final SagaOrchestrator sagaOrchestrator;
    private final TransferSagaDefinition transferDefinition;
    private final ExternalStatementRepository statementRepository;

    public DemoDataSeeder(AccountCommandService commandService,
                          AccountBalanceRepository balanceRepository,
                          SagaOrchestrator sagaOrchestrator,
                          TransferSagaDefinition transferDefinition,
                          ExternalStatementRepository statementRepository) {
        this.commandService = commandService;
        this.balanceRepository = balanceRepository;
        this.sagaOrchestrator = sagaOrchestrator;
        this.transferDefinition = transferDefinition;
        this.statementRepository = statementRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<AccountBalanceView> existing = balanceRepository.findAll();
        if (!existing.isEmpty()) {
            log.info("Demo seed skipped: {} accounts already present", existing.size());
            return;
        }

        log.info("Demo seed: starting");

        // Open three accounts.
        String aliceId = commandService.openAccount("demo-alice", "Alice Chen", "USD");
        String bobId = commandService.openAccount("demo-bob", "Bob Patel", "USD");
        String carolId = commandService.openAccount("demo-carol", "Carol Ng", "USD");

        // Fund them.
        commandService.deposit(aliceId, new BigDecimal("5000.00"), "Initial payroll", null);
        commandService.deposit(bobId, new BigDecimal("2500.00"), "Initial payroll", null);
        commandService.deposit(carolId, new BigDecimal("750.00"), "Initial payroll", null);

        // A small supplementary deposit + withdrawal for history.
        commandService.deposit(aliceId, new BigDecimal("1200.00"), "Client invoice A-1044", null);
        commandService.withdraw(aliceId, new BigDecimal("350.00"), "ATM withdrawal", null);

        // Run a transfer saga Alice → Bob.
        Instant transferAt = Instant.now();
        TransferSagaContext transferContext = new TransferSagaContext(
                UUID.randomUUID().toString(),
                aliceId,
                bobId,
                new BigDecimal("800.00"),
                "Rent split"
        );
        SagaResult transferResult = sagaOrchestrator.start(transferDefinition, transferContext);
        log.info("Demo seed: transfer saga {} finished with status {}",
                transferResult.sagaId(), transferResult.status());

        // Drop some external statements so reconciliation has data. One matches the transfer
        // (so reconciliation can show a match), one is a MISSING_INTERNAL (bank sees activity
        // the engine has no record of).
        statementRepository.insertIfAbsent(new ExternalStatement(
                UUID.randomUUID(),
                "DEMO-BANK",
                bobId,
                "EXT-" + UUID.randomUUID().toString().substring(0, 8),
                new BigDecimal("800.00"),
                "USD",
                "Incoming transfer",
                transferAt.plus(Duration.ofMinutes(2)),
                false,
                null
        ));
        statementRepository.insertIfAbsent(new ExternalStatement(
                UUID.randomUUID(),
                "DEMO-BANK",
                carolId,
                "EXT-" + UUID.randomUUID().toString().substring(0, 8),
                new BigDecimal("42.50"),
                "USD",
                "Interest accrual (unrecorded)",
                Instant.now().minus(Duration.ofHours(1)),
                false,
                null
        ));

        log.info("Demo seed: complete. Accounts={} transferStatus={}",
                List.of(aliceId, bobId, carolId), transferResult.status());
    }
}

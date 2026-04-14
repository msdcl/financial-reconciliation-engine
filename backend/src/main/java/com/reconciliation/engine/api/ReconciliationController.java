package com.reconciliation.engine.api;

import com.reconciliation.engine.api.dto.ReconciliationRunRequest;
import com.reconciliation.engine.reconciliation.CsvStatementParser;
import com.reconciliation.engine.reconciliation.Discrepancy;
import com.reconciliation.engine.reconciliation.DiscrepancyRepository;
import com.reconciliation.engine.reconciliation.ExternalStatement;
import com.reconciliation.engine.reconciliation.ExternalStatementRepository;
import com.reconciliation.engine.reconciliation.ReconciliationEngine;
import com.reconciliation.engine.reconciliation.ReconciliationRun;
import com.reconciliation.engine.reconciliation.ReconciliationRunRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/reconciliation")
public class ReconciliationController {

    private final CsvStatementParser csvParser;
    private final ExternalStatementRepository statementRepository;
    private final ReconciliationEngine engine;
    private final ReconciliationRunRepository runRepository;
    private final DiscrepancyRepository discrepancyRepository;

    public ReconciliationController(CsvStatementParser csvParser,
                                    ExternalStatementRepository statementRepository,
                                    ReconciliationEngine engine,
                                    ReconciliationRunRepository runRepository,
                                    DiscrepancyRepository discrepancyRepository) {
        this.csvParser = csvParser;
        this.statementRepository = statementRepository;
        this.engine = engine;
        this.runRepository = runRepository;
        this.discrepancyRepository = discrepancyRepository;
    }

    @PostMapping("/statements/upload")
    public ResponseEntity<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) throws IOException {
        List<ExternalStatement> parsed = csvParser.parse(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8));
        int inserted = 0;
        int skipped = 0;
        for (ExternalStatement s : parsed) {
            if (statementRepository.insertIfAbsent(s)) inserted++;
            else skipped++;
        }
        return ResponseEntity.ok(Map.of(
                "parsed", parsed.size(),
                "inserted", inserted,
                "skipped", skipped
        ));
    }

    @PostMapping("/run")
    public ResponseEntity<Map<String, Object>> run(@Valid @RequestBody ReconciliationRunRequest request) {
        UUID runId = engine.reconcile(request.periodStart(), request.periodEnd());
        ReconciliationRun run = runRepository.findById(runId).orElseThrow();
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                "runId", runId,
                "status", run.status(),
                "internalCount", run.internalCount(),
                "externalCount", run.externalCount(),
                "matchedCount", run.matchedCount(),
                "discrepancyCount", run.discrepancyCount()
        ));
    }

    @GetMapping("/runs")
    public List<ReconciliationRun> recentRuns(@RequestParam(defaultValue = "20") int limit) {
        return runRepository.findRecent(limit);
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<ReconciliationRun> getRun(@PathVariable UUID runId) {
        return runRepository.findById(runId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/runs/{runId}/discrepancies")
    public List<Discrepancy> discrepancies(@PathVariable UUID runId) {
        return discrepancyRepository.findByRun(runId);
    }
}

package com.reconciliation.engine.api;

import com.reconciliation.engine.api.dto.TransferRequest;
import com.reconciliation.engine.api.dto.TransferResponse;
import com.reconciliation.engine.saga.SagaOrchestrator;
import com.reconciliation.engine.saga.SagaResult;
import com.reconciliation.engine.saga.transfer.TransferSagaContext;
import com.reconciliation.engine.saga.transfer.TransferSagaDefinition;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private final SagaOrchestrator orchestrator;
    private final TransferSagaDefinition definition;

    public TransferController(SagaOrchestrator orchestrator, TransferSagaDefinition definition) {
        this.orchestrator = orchestrator;
        this.definition = definition;
    }

    @PostMapping
    public ResponseEntity<TransferResponse> transfer(@Valid @RequestBody TransferRequest request) {
        String transferId = UUID.randomUUID().toString();
        TransferSagaContext context = new TransferSagaContext(
                transferId,
                request.sourceAccountId(),
                request.targetAccountId(),
                request.amount(),
                request.reference()
        );
        SagaResult result = orchestrator.start(definition, context);
        TransferResponse body = new TransferResponse(
                transferId, result.sagaId(), result.status().name(), result.error()
        );
        HttpStatus status = result.succeeded() ? HttpStatus.ACCEPTED : HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).body(body);
    }
}

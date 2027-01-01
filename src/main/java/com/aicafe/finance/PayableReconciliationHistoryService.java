package com.aicafe.finance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PayableReconciliationHistoryService {
    private final AccountingPayableReconciliationService reconciliation;
    private final PayableReconciliationSnapshotRepository snapshots;
    private final ObjectMapper mapper;

    public PayableReconciliationHistoryService(AccountingPayableReconciliationService reconciliation,
            PayableReconciliationSnapshotRepository snapshots, ObjectMapper mapper) {
        this.reconciliation = reconciliation;
        this.snapshots = snapshots;
        this.mapper = mapper;
    }

    @Transactional
    public SnapshotView capture(LocalDate asOfDate, String actor) {
        var result = reconciliation.reconcile(asOfDate);
        try {
            String json = mapper.writeValueAsString(result);
            var saved = snapshots.saveAndFlush(new PayableReconciliationSnapshot(
                result.asOfDate(), actor, json));
            return view(saved);
        } catch (JsonProcessingException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                "The reconciliation snapshot could not be serialized.", ex);
        }
    }

    @Transactional(readOnly = true)
    public List<SnapshotSummary> history() {
        return snapshots.findTop100ByOrderByCapturedAtDesc().stream()
            .map(s -> new SnapshotSummary(s.getId(), s.getAsOfDate(), s.getCapturedAt(), s.getCapturedBy()))
            .toList();
    }

    @Transactional(readOnly = true)
    public SnapshotView get(UUID id) {
        var snapshot = snapshots.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Reconciliation snapshot not found."));
        return view(snapshot);
    }

    private SnapshotView view(PayableReconciliationSnapshot snapshot) {
        try {
            var result = mapper.readValue(snapshot.getSnapshotJson(),
                AccountingPayableReconciliationService.ReconciliationView.class);
            return new SnapshotView(snapshot.getId(), snapshot.getAsOfDate(), snapshot.getCapturedAt(),
                snapshot.getCapturedBy(), result);
        } catch (JsonProcessingException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                "The stored reconciliation snapshot could not be read.", ex);
        }
    }

    public record SnapshotSummary(UUID id, LocalDate asOfDate, java.time.Instant capturedAt, String capturedBy) {}
    public record SnapshotView(UUID id, LocalDate asOfDate, java.time.Instant capturedAt,
        String capturedBy, AccountingPayableReconciliationService.ReconciliationView reconciliation) {}
}

package com.aicafe.tables;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.aicafe.orders.CafeOrderRepository;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/staff/tables")
public class TableServiceController {
    private final CafeTableRepository tables;
    private final CafeOrderRepository orders;

    public TableServiceController(CafeTableRepository tables, CafeOrderRepository orders) {
        this.tables = tables;
        this.orders = orders;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<TableResponse> list() {
        return tables.findAllByOrderByLabelAsc().stream().map(this::response).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public TableResponse create(@Valid @RequestBody CreateTableRequest request) {
        String label = request.label().trim();
        if (tables.existsByLabelIgnoreCase(label)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A table with that label already exists");
        }
        return response(tables.save(new CafeTable(label, request.seats())));
    }

    @PatchMapping("/{id}/status")
    @Transactional
    public TableResponse updateStatus(@PathVariable UUID id,
                                      @Valid @RequestBody UpdateTableStatusRequest request) {
        CafeTable table = tables.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Table not found"));
        if (request.status() != CafeTableStatus.OCCUPIED
                && orders.existsByTableIdAndStatusIn(id, List.of("RECEIVED", "ACCEPTED", "PREPARING", "READY"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "This table still has active assigned orders");
        }
        table.updateStatus(request.status());
        return response(table);
    }

    private TableResponse response(CafeTable table) {
        return new TableResponse(table.getId(), table.getLabel(), table.getSeats(),
            table.getStatus().name(), table.getUpdatedAt());
    }

    public record CreateTableRequest(
        @NotBlank @Size(max = 40) String label,
        @Min(1) @Max(20) int seats
    ) {}
    public record UpdateTableStatusRequest(@NotNull CafeTableStatus status) {}
    public record TableResponse(UUID id, String label, int seats, String status, Instant updatedAt) {}
}

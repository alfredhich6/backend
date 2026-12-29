package com.aicafe.tables;

import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tables")
public class PublicTableController {
    private final CafeTableRepository tables;
    public PublicTableController(CafeTableRepository tables) { this.tables = tables; }

    @GetMapping("/available")
    public List<AvailableTableResponse> available() {
        return tables.findAllByStatusOrderByLabelAsc(CafeTableStatus.AVAILABLE).stream()
            .map(table -> new AvailableTableResponse(table.getId(), table.getLabel(), table.getSeats()))
            .toList();
    }

    public record AvailableTableResponse(java.util.UUID id, String label, int seats) {}
}

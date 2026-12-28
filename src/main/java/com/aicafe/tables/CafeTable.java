package com.aicafe.tables;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "cafe_tables")
public class CafeTable {
    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false, length = 40)
    private String label;

    @Column(nullable = false)
    private int seats;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CafeTableStatus status;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CafeTable() {}

    public CafeTable(String label, int seats) {
        this.label = label.trim();
        this.seats = seats;
        this.status = CafeTableStatus.AVAILABLE;
        this.updatedAt = Instant.now();
    }

    public void updateStatus(CafeTableStatus status) {
        this.status = status;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getLabel() { return label; }
    public int getSeats() { return seats; }
    public CafeTableStatus getStatus() { return status; }
    public Instant getUpdatedAt() { return updatedAt; }
}

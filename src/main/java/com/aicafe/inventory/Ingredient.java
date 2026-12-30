package com.aicafe.inventory;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ingredients")
public class Ingredient {
    @Id @GeneratedValue private UUID id;
    @Column(nullable = false, length = 120) private String name;
    @Column(name = "base_unit", nullable = false, length = 12) private String baseUnit;
    @Column(length = 500) private String notes;
    @Column(nullable = false) private boolean active = true;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    protected Ingredient() {}
    public Ingredient(String name, String baseUnit, String notes) {
        this.name = name.trim();
        this.baseUnit = baseUnit;
        this.notes = clean(notes);
        this.createdAt = Instant.now();
    }
    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getBaseUnit() { return baseUnit; }
    public String getNotes() { return notes; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public void setActive(boolean active) { this.active = active; }
}

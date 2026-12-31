package com.aicafe.finance;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "suppliers")
public class Supplier {
    @Id @GeneratedValue private UUID id;
    @Column(nullable = false, length = 120) private String name;
    @Column(name = "contact_name", length = 100) private String contactName;
    @Column(length = 254) private String email;
    @Column(length = 40) private String phone;
    @Column(length = 300) private String address;
    @Column(name = "tax_identifier", length = 80) private String taxIdentifier;
    @Column(length = 1000) private String notes;
    @Column(nullable = false) private boolean active = true;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    protected Supplier() {}
    public Supplier(String name, String contactName, String email, String phone, String address,
                     String taxIdentifier, String notes) {
        this.name = name.trim();
        this.contactName = clean(contactName);
        this.email = clean(email);
        this.phone = clean(phone);
        this.address = clean(address);
        this.taxIdentifier = clean(taxIdentifier);
        this.notes = clean(notes);
        this.createdAt = Instant.now();
    }
    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getContactName() { return contactName; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public String getAddress() { return address; }
    public String getTaxIdentifier() { return taxIdentifier; }
    public String getNotes() { return notes; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
}

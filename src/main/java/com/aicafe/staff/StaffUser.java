package com.aicafe.staff;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "staff_users")
public class StaffUser {
    @Id @GeneratedValue private UUID id;
    @Column(nullable = false, length = 32) private String username;
    @Column(name = "password_hash", nullable = false, length = 100) private String passwordHash;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private StaffRole role;
    @Column(nullable = false) private boolean active = true;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    protected StaffUser() {}
    public StaffUser(String username, String passwordHash, StaffRole role) {
        this.username=username; this.passwordHash=passwordHash; this.role=role; this.active=true; this.createdAt=Instant.now();
    }
    public UUID getId(){return id;}
    public String getUsername(){return username;}
    public String passwordHashForAuthentication(){return passwordHash;}
    public StaffRole getRole(){return role;}
    public boolean isActive(){return active;}
    public Instant getCreatedAt(){return createdAt;}
    public void setActive(boolean active){this.active=active;}
    public void setRole(StaffRole role){this.role=role;}
}
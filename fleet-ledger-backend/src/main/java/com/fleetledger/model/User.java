package com.fleetledger.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fleetledger.util.PublicIdGenerator;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.Locale;

@Entity
@Table(
        name = "users",
        indexes = {
                @Index(name = "idx_users_owner_role", columnList = "owner_id, role")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, unique = true, length = 160)
    private String email;

    @Column(length = 25)
    private String phone;

    @Column(name = "public_id", unique = true, nullable = false, updatable = false, length = 32)
    private String publicId;

    @JsonIgnore
    @Column(nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    /** For DRIVER accounts, links to the owning OWNER user ID. */
    @Column(name = "owner_id")
    private Long ownerId;

    @Column(length = 300)
    private String photoUrl;

    @Column(length = 40)
    private String drivingLicenseNumber;

    @Column(length = 20)
    @Builder.Default
    private String preferredLanguage = "ENGLISH";

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @PrePersist
    protected void onCreate() {
        if (this.email != null) {
            this.email = this.email.trim().toLowerCase(Locale.ROOT);
        }
        if (this.publicId == null || this.publicId.isBlank()) {
            this.publicId = PublicIdGenerator.generate("USR");
        }
        if (this.preferredLanguage == null || this.preferredLanguage.isBlank()) {
            this.preferredLanguage = "ENGLISH";
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }
}
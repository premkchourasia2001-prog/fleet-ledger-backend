package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "platform_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlatformSettings {

    @Id
    private Long id; // single row with id = 1L

    @Enumerated(EnumType.STRING)
    @Column(name = "otp_channel", nullable = false, length = 16)
    @Builder.Default
    private OtpChannel otpChannel = OtpChannel.EMAIL;

    @Column(name = "otp_expiry_minutes", nullable = false)
    @Builder.Default
    private int otpExpiryMinutes = 5;

    @Column(name = "max_resend_per_hour", nullable = false)
    @Builder.Default
    private int maxResendPerHour = 5;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    protected void touch() {
        this.updatedAt = Instant.now();
    }
}
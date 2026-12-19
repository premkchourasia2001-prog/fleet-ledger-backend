package com.fleetledger.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "anti_theft_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AntiTheftSettings {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long ownerId;

    @Column(nullable = false)
    @Builder.Default
    private Integer duplicateTollWindowMinutes = 30;

    @Column(nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal lowFastagThreshold = BigDecimal.valueOf(500);

    @Column(nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal mileageDropPercent = BigDecimal.valueOf(15);

    @Column(nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal voiceFlagThreshold = BigDecimal.valueOf(1000);
}

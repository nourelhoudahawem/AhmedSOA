package com.pawcare.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

public record Animal(
        Long id,
        Long ownerId,
        String name,
        String speciesCode,
        String breedCode,
        LocalDate birthDate,
        Sex sex,
        BigDecimal weightKg,
        boolean active,
        LocalDateTime createdAt,
        String photoPath) {

    public Animal {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(speciesCode, "speciesCode");
        Objects.requireNonNull(breedCode, "breedCode");
        Objects.requireNonNull(sex, "sex");
        if (weightKg != null && weightKg.signum() <= 0) {
            throw new IllegalArgumentException("weightKg doit être strictement positif lorsqu'il est renseigné.");
        }
        if (id != null) {
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }
}

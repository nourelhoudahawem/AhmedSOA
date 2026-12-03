package com.pawcare.service;

import com.pawcare.config.DatabaseConfig;
import com.pawcare.dao.AnimalDao;
import com.pawcare.dao.JdbcExecutor;
import com.pawcare.dao.MedicalRecordDao;
import com.pawcare.exception.EntityNotFoundException;
import com.pawcare.exception.ValidationException;
import com.pawcare.exception.ApiException;
import com.pawcare.model.Animal;
import com.pawcare.model.MedicalRecord;
import com.pawcare.model.Sex;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Owner-scoped animal operations. */
public final class AnimalService {
    private final JdbcExecutor jdbc;
    private final AnimalDao animals;
    private final MedicalRecordDao medicalRecords;
    private final CatalogXmlService catalog;

    public AnimalService() {
        this(new JdbcExecutor(DatabaseConfig::getConnection), CatalogXmlService.getDefaultInstance());
    }

    public AnimalService(JdbcExecutor jdbc, CatalogXmlService catalog) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.animals = new AnimalDao(jdbc);
        this.medicalRecords = new MedicalRecordDao(jdbc);
        this.catalog = Objects.requireNonNull(catalog, "catalog");
    }

    public List<Animal> findByOwnerId(long ownerId) {
        requirePositiveId(ownerId, "L'identifiant du propriétaire doit être positif.");
        return animals.findByOwnerId(ownerId);
    }

    public Animal findByIdForOwner(long id, long ownerId) {
        requirePositiveId(id, "L'identifiant de l'animal doit être positif.");
        requirePositiveId(ownerId, "L'identifiant du propriétaire doit être positif.");
        Animal animal = animals.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Animal introuvable."));
        ensureOwner(animal, ownerId);
        return animal;
    }

    public Animal create(long ownerId, String name, String speciesCode, String breedCode,
                         LocalDate birthDate, Sex sex, BigDecimal weightKg) {
        requirePositiveId(ownerId, "L'identifiant du propriétaire doit être positif.");
        validateFields(name, speciesCode, breedCode, sex, weightKg);
        if (!catalog.isValidSpeciesAndBreed(speciesCode.strip(), breedCode.strip())) {
            throw new ValidationException("Le couple espèce/race est invalide.");
        }

        Animal newAnimal = new Animal(null, ownerId, name.strip(), speciesCode.strip(), breedCode.strip(),
                birthDate, sex, weightKg, true, null, null);
        return jdbc.inTransaction(connection -> {
            Animal created = animals.create(newAnimal);
            medicalRecords.create(new MedicalRecord(null, created.id(), null, null, null, null));
            return created;
        });
    }

    public Animal update(long id, long ownerId, String name, String speciesCode, String breedCode,
                         LocalDate birthDate, Sex sex, BigDecimal weightKg) {
        requirePositiveId(id, "L'identifiant de l'animal doit être positif.");
        requirePositiveId(ownerId, "L'identifiant du propriétaire doit être positif.");
        validateFields(name, speciesCode, breedCode, sex, weightKg);
        if (!catalog.isValidSpeciesAndBreed(speciesCode.strip(), breedCode.strip())) {
            throw new ValidationException("Le couple espèce/race est invalide.");
        }

        return jdbc.inTransaction(connection -> {
            Animal existing = animals.findById(id)
                    .orElseThrow(() -> new EntityNotFoundException("Animal introuvable."));
            ensureOwner(existing, ownerId);
            Animal updated = new Animal(existing.id(), existing.ownerId(), name.strip(), speciesCode.strip(),
                    breedCode.strip(), birthDate, sex, weightKg, existing.active(), existing.createdAt(),
                    existing.photoPath());
            return animals.update(updated)
                    .orElseThrow(() -> new EntityNotFoundException("Animal introuvable."));
        });
    }

    private static void validateFields(String name, String speciesCode, String breedCode, Sex sex,
                                      BigDecimal weightKg) {
        requireText(name, "Le nom de l'animal est obligatoire.", 80);
        requireText(speciesCode, "Le code espèce est obligatoire.", 30);
        requireText(breedCode, "Le code race est obligatoire.", 30);
        if (sex == null) throw new ValidationException("Le sexe de l'animal est obligatoire.");
        if (weightKg != null && (weightKg.signum() <= 0 || weightKg.precision() > 6
                || weightKg.scale() > 2)) {
            throw new ValidationException("Le poids doit être positif et respecter le format DECIMAL(6,2).");
        }
    }

    private static void requireText(String value, String message, int maxLength) {
        if (value == null || value.isBlank() || value.strip().length() > maxLength) {
            throw new ValidationException(message);
        }
    }

    private static void requirePositiveId(long id, String message) {
        if (id <= 0) throw new ValidationException(message);
    }

    private static void ensureOwner(Animal animal, long ownerId) {
        if (animal.ownerId() != ownerId) {
            throw ApiException.forbidden("Cet animal n'appartient pas au propriétaire authentifié.");
        }
    }
}

package com.pawcare.service;

import com.pawcare.dao.AdoptionListingDao;
import com.pawcare.dao.AdoptionRequestDao;
import com.pawcare.dao.AnimalDao;
import com.pawcare.dao.AppointmentDao;
import com.pawcare.dao.JdbcExecutor;
import com.pawcare.dao.MedicalRecordDao;
import com.pawcare.exception.ApiException;
import com.pawcare.exception.BusinessException;
import com.pawcare.exception.ConflictException;
import com.pawcare.exception.EntityNotFoundException;
import com.pawcare.exception.TransactionException;
import com.pawcare.exception.ValidationException;
import com.pawcare.model.AdoptionListing;
import com.pawcare.model.AdoptionRequest;
import com.pawcare.model.AdoptionRequestStatus;
import com.pawcare.model.AdoptionStatus;
import com.pawcare.model.Animal;
import com.pawcare.model.ModerationStatus;
import com.pawcare.model.MedicalRecord;
import com.pawcare.model.Sex;

import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Objects;

/** Owner and administrator adoption workflows; composite transfer writes share one JDBC transaction. */
public final class AdoptionService {
    private static final String OTHER_REQUESTS_NOTE = "Animal déjà adopté";

    private final JdbcExecutor jdbc;
    private final AdoptionListingDao listings;
    private final AdoptionRequestDao requests;
    private final AnimalDao animals;
    private final AppointmentDao appointments;
    private final MedicalRecordDao medicalRecords;
    private final CatalogXmlService catalog;

    public AdoptionService(JdbcExecutor jdbc, CatalogXmlService catalog) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.listings = new AdoptionListingDao(jdbc);
        this.requests = new AdoptionRequestDao(jdbc);
        this.animals = new AnimalDao(jdbc);
        this.appointments = new AppointmentDao(jdbc);
        this.medicalRecords = new MedicalRecordDao(jdbc);
        this.catalog = Objects.requireNonNull(catalog, "catalog");
    }

    public List<AdoptionListing> findPublicAvailable() { return listings.findPublicAvailable(); }

    public List<AdoptionListing> findByOwner(long ownerId) {
        requireId(ownerId, "L'identifiant du propriétaire doit être positif.");
        return listings.findByPublisherId(ownerId);
    }

    public List<AdoptionRequest> findRequestsForOwnerListing(long listingId, long ownerId) {
        requireIds(listingId, ownerId);
        AdoptionListing listing = getListing(listingId);
        ensurePublisher(listing, ownerId);
        return requests.findByListingId(listingId);
    }

    /** Creates an a-priori moderated listing; a linked animal is locked and validated first. */
    public AdoptionListing createListing(long ownerId, Long animalId, String title, String animalName,
            String speciesCode, String breedCode, Integer ageMonths, Sex sex, String description,
            String city, String photoPath) {
        requireId(ownerId, "L'identifiant du propriétaire doit être positif.");
        requireText(title, 140, "Le titre est obligatoire ou trop long.");
        requireText(description, Integer.MAX_VALUE, "La description est obligatoire.");
        requireText(city, 100, "La ville est obligatoire ou trop longue.");
        if (photoPath == null || photoPath.isBlank()) throw new ValidationException("La photo de l'annonce est obligatoire.");

        if (animalId == null) {
            validateAnimalDetails(animalName, speciesCode, breedCode, ageMonths, sex);
            if (!catalog.isValidSpeciesAndBreed(speciesCode.strip(), breedCode.strip()))
                throw new ValidationException("Le couple espèce/race est invalide.");
        } else {
            requireId(animalId, "L'identifiant de l'animal doit être positif.");
        }

        return inBusinessTransaction(() -> jdbc.inTransaction(connection -> {
            Long linkedAnimalId = animalId;
            String resolvedName = animalName == null ? null : animalName.strip();
            String resolvedSpecies = speciesCode == null ? null : speciesCode.strip();
            String resolvedBreed = breedCode == null ? null : breedCode.strip();
            Integer resolvedAge = ageMonths;
            Sex resolvedSex = sex;
            if (animalId != null) {
                requireId(animalId, "L'identifiant de l'animal doit être positif.");
                Animal animal = animals.findByIdForUpdate(animalId)
                        .orElseThrow(() -> new EntityNotFoundException("Animal introuvable."));
                ensureAnimalOwner(animal, ownerId);
                if (!animal.active()) throw new ConflictException("Un animal inactif ne peut pas être publié.");
                if (appointments.hasFutureAcceptedForAnimal(animalId)) {
                    throw new ConflictException("L'animal a un rendez-vous accepté futur.");
                }
                if (listings.existsAvailableForAnimal(animalId)) {
                    throw new ConflictException("Une annonce disponible existe déjà pour cet animal.");
                }
                resolvedName = animal.name();
                resolvedSpecies = animal.speciesCode();
                resolvedBreed = animal.breedCode();
                resolvedAge = animal.birthDate() == null ? null
                        : Math.max(0, Period.between(animal.birthDate(), LocalDate.now()).getYears() * 12
                                + Period.between(animal.birthDate(), LocalDate.now()).getMonths());
                resolvedSex = animal.sex();
                if (!catalog.isValidSpeciesAndBreed(resolvedSpecies, resolvedBreed)) {
                    throw new ValidationException("Le couple espèce/race de l'animal est invalide dans le catalogue.");
                }
            }
            AdoptionListing listing = new AdoptionListing(null, ownerId, linkedAnimalId, title.strip(), resolvedName,
                    resolvedSpecies, resolvedBreed, resolvedAge, resolvedSex, description.strip(), city.strip(), photoPath,
                    AdoptionStatus.AVAILABLE, ModerationStatus.PENDING_REVIEW, null, null, null, null, null);
            return listings.create(listing);
        }));
    }

    public AdoptionListing updateListing(long listingId, long ownerId, String title, String animalName,
            String speciesCode, String breedCode, Integer ageMonths, Sex sex, String description, String city) {
        requireIds(listingId, ownerId);
        requireText(title, 140, "Le titre est obligatoire ou trop long.");
        requireText(description, Integer.MAX_VALUE, "La description est obligatoire.");
        requireText(city, 100, "La ville est obligatoire ou trop longue.");
        return inBusinessTransaction(() -> jdbc.inTransaction(connection -> {
            AdoptionListing current = listings.findByIdForUpdate(listingId)
                    .orElseThrow(() -> new EntityNotFoundException("Annonce introuvable."));
            ensurePublisher(current, ownerId);
            if (current.adoptionStatus() != AdoptionStatus.AVAILABLE) {
                throw new ConflictException("Une annonce clôturée ou adoptée ne peut pas être modifiée.");
            }
            String updatedAnimalName;
            String updatedSpecies;
            String updatedBreed;
            Integer updatedAge;
            Sex updatedSex;
            if (current.animalId() != null) {
                Animal linkedAnimal = animals.findByIdForUpdate(current.animalId())
                        .orElseThrow(() -> new EntityNotFoundException("Animal associé introuvable."));
                ensureAnimalOwner(linkedAnimal, ownerId);
                updatedAnimalName = linkedAnimal.name();
                updatedSpecies = linkedAnimal.speciesCode();
                updatedBreed = linkedAnimal.breedCode();
                updatedAge = linkedAnimal.birthDate() == null ? null
                        : Math.max(0, Period.between(linkedAnimal.birthDate(), LocalDate.now()).getYears() * 12
                                + Period.between(linkedAnimal.birthDate(), LocalDate.now()).getMonths());
                updatedSex = linkedAnimal.sex();
            } else {
                validateAnimalDetails(animalName, speciesCode, breedCode, ageMonths, sex);
                if (!catalog.isValidSpeciesAndBreed(speciesCode.strip(), breedCode.strip())) {
                    throw new ValidationException("Le couple espèce/race est invalide.");
                }
                updatedAnimalName = animalName.strip();
                updatedSpecies = speciesCode.strip();
                updatedBreed = breedCode.strip();
                updatedAge = ageMonths;
                updatedSex = sex;
            }
            AdoptionListing content = new AdoptionListing(current.id(), current.publisherId(), current.animalId(),
                    title.strip(), updatedAnimalName, updatedSpecies, updatedBreed, updatedAge, updatedSex,
                    description.strip(), city.strip(), current.photoPath(), current.adoptionStatus(),
                    current.moderationStatus(), current.moderationReason(), current.moderatedBy(), current.moderatedAt(),
                    current.createdAt(), current.updatedAt());
            return listings.updateContent(content).orElseThrow(() -> new EntityNotFoundException("Annonce introuvable."));
        }));
    }

    public void closeListing(long listingId, long ownerId) {
        requireIds(listingId, ownerId);
        inBusinessTransaction(() -> jdbc.inTransaction(connection -> {
            AdoptionListing current = listings.findByIdForUpdate(listingId)
                    .orElseThrow(() -> new EntityNotFoundException("Annonce introuvable."));
            ensurePublisher(current, ownerId);
            if (current.adoptionStatus() != AdoptionStatus.AVAILABLE || !listings.close(listingId)) {
                throw new ConflictException("L'annonce n'est plus disponible.");
            }
            return null;
        }));
    }

    public String updateListingPhoto(long listingId, long ownerId, String photoPath) {
        requireIds(listingId, ownerId);
        if (photoPath == null || photoPath.isBlank()) throw new ValidationException("La photo de l'annonce est obligatoire.");
        return inBusinessTransaction(() -> jdbc.inTransaction(connection -> {
            AdoptionListing current = listings.findByIdForUpdate(listingId)
                    .orElseThrow(() -> new EntityNotFoundException("Annonce introuvable."));
            ensurePublisher(current, ownerId);
            if (current.adoptionStatus() != AdoptionStatus.AVAILABLE || !listings.updatePhoto(listingId, photoPath)) {
                throw new ConflictException("L'annonce n'est plus disponible pour modifier sa photo.");
            }
            return current.photoPath();
        }));
    }

    /** Used only for post-commit cleanup; true means a listing still uses this stored file. */
    public boolean isPhotoPathReferenced(String photoPath) {
        if (photoPath == null || photoPath.isBlank()) return false;
        return listings.isPhotoPathReferenced(photoPath);
    }

    public AdoptionRequest cancelRequest(long requestId, long requesterId) {
        requireIds(requestId, requesterId);
        return inBusinessTransaction(() -> jdbc.inTransaction(connection -> {
            AdoptionRequest firstRead = requests.findById(requestId)
                    .orElseThrow(() -> new EntityNotFoundException("Demande d'adoption introuvable."));
            listings.findByIdForUpdate(firstRead.listingId())
                    .orElseThrow(() -> new EntityNotFoundException("Annonce d'adoption introuvable."));
            AdoptionRequest current = requests.findByIdForUpdate(requestId)
                    .orElseThrow(() -> new EntityNotFoundException("Demande d'adoption introuvable."));
            if (current.requesterId() != requesterId) throw ApiException.forbidden("Cette demande ne vous appartient pas.");
            if (current.status() != AdoptionRequestStatus.PENDING || !requests.cancelPending(requestId)) {
                throw new ConflictException("Seule une demande en attente peut être annulée.");
            }
            return requests.findById(requestId).orElse(current);
        }));
    }

    public AdoptionRequest rejectRequest(long listingId, long requestId, long ownerId, String note) {
        requireIds(listingId, requestId, ownerId);
        return inBusinessTransaction(() -> jdbc.inTransaction(connection -> {
            AdoptionListing listing = listings.findByIdForUpdate(listingId)
                    .orElseThrow(() -> new EntityNotFoundException("Annonce d'adoption introuvable."));
            ensurePublisher(listing, ownerId);
            if (listing.adoptionStatus() != AdoptionStatus.AVAILABLE) throw new ConflictException("L'annonce n'est plus disponible.");
            AdoptionRequest request = requests.findByIdForUpdate(requestId)
                    .orElseThrow(() -> new EntityNotFoundException("Demande d'adoption introuvable."));
            validateRequestForListing(request, listingId);
            if (request.status() != AdoptionRequestStatus.PENDING || !requests.rejectPending(requestId, note)) {
                throw new ConflictException("Seule une demande en attente peut être refusée.");
            }
            return requests.findById(requestId).orElse(request);
        }));
    }

    /** Resolves the immutable listing association, then applies the owner's decision transactionally. */
    public AdoptionRequest decideRequest(long requestId, long ownerId, String decision, String note) {
        requireIds(requestId, ownerId);
        AdoptionRequest request = requests.findById(requestId)
                .orElseThrow(() -> new EntityNotFoundException("Demande d'adoption introuvable."));
        String action = decision == null ? "" : decision.strip().toUpperCase();
        if ("ACCEPT".equals(action) || "ACCEPTED".equals(action)) {
            return acceptRequest(request.listingId(), requestId, ownerId, note);
        }
        if ("REJECT".equals(action) || "REJECTED".equals(action)) {
            return rejectRequest(request.listingId(), requestId, ownerId, note);
        }
        throw new ValidationException("La décision doit être ACCEPT ou REJECT.");
    }

    /** Atomically transfers an existing animal or creates the documented animal and initial record. */
    public AdoptionRequest acceptRequest(long listingId, long requestId, long ownerId, String note) {
        requireIds(listingId, requestId, ownerId);
        return inBusinessTransaction(() -> jdbc.inTransaction(connection -> {
            AdoptionListing listing = listings.findByIdForUpdate(listingId)
                    .orElseThrow(() -> new EntityNotFoundException("Annonce d'adoption introuvable."));
            ensurePublisher(listing, ownerId);
            if (listing.adoptionStatus() != AdoptionStatus.AVAILABLE
                    || listing.moderationStatus() != ModerationStatus.APPROVED) {
                throw new ConflictException("L'annonce n'est pas approuvée et disponible.");
            }
            AdoptionRequest request = requests.findByIdForUpdate(requestId)
                    .orElseThrow(() -> new EntityNotFoundException("Demande d'adoption introuvable."));
            validateRequestForListing(request, listingId);
            if (request.requesterId() == listing.publisherId())
                throw new ConflictException("Le propriétaire ne peut pas adopter sa propre annonce.");
            if (request.status() != AdoptionRequestStatus.PENDING) throw new ConflictException("La demande n'est plus en attente.");

            Long animalId = listing.animalId();
            if (animalId == null) {
                LocalDate birthDate = listing.ageMonths() == null ? null : LocalDate.now().minusMonths(listing.ageMonths());
                Animal created = animals.create(new Animal(null, request.requesterId(), listing.animalName(),
                        listing.speciesCode(), listing.breedCode(), birthDate, listing.sex(), null, true, null, null));
                medicalRecords.create(new MedicalRecord(null, created.id(), null, null, null, null));
                animalId = created.id();
            } else {
                Animal animal = animals.findByIdForUpdate(animalId)
                        .orElseThrow(() -> new EntityNotFoundException("L'animal associé à l'annonce est introuvable."));
                if (animal.ownerId() != listing.publisherId()) {
                    throw new ConflictException("Le propriétaire actuel de l'animal ne correspond plus à l'annonce.");
                }
                if (appointments.hasFutureAcceptedForAnimal(animalId)) {
                    throw new ConflictException("L'animal a un rendez-vous accepté futur; le transfert est impossible.");
                }
                appointments.cancelPendingForAnimalAndOwner(animalId, listing.publisherId());
                if (!animals.transferOwner(animalId, listing.publisherId(), request.requesterId())) {
                    throw new ConflictException("Le propriétaire de l'animal a changé; réessayez.");
                }
            }
            if (!requests.acceptPending(listingId, requestId, note)) {
                throw new ConflictException("La demande a changé; rechargez puis réessayez.");
            }
            requests.rejectOtherPending(listingId, requestId, OTHER_REQUESTS_NOTE);
            if (!listings.completeAdoption(listingId, animalId)) {
                throw new ConflictException("L'annonce a changé; aucune adoption n'a été enregistrée.");
            }
            return requests.findById(requestId).orElseThrow(
                    () -> new EntityNotFoundException("Demande d'adoption introuvable après validation."));
        }));
    }

    public List<AdoptionListing> findPendingModeration() { return listings.findPendingModeration(); }

    public boolean moderate(long listingId, ModerationStatus decision, String reason, long administratorId) {
        requireIds(listingId, administratorId);
        if (decision == null) throw new ValidationException("La décision de modération est obligatoire.");
        if (decision == ModerationStatus.REJECTED && (reason == null || reason.isBlank())) {
            throw new ValidationException("Un motif est obligatoire pour une annonce rejetée.");
        }
        if (decision != ModerationStatus.APPROVED && decision != ModerationStatus.REJECTED) {
            throw new ValidationException("La décision doit être APPROVED ou REJECTED.");
        }
        return listings.moderate(listingId, decision, reason, administratorId);
    }

    private AdoptionListing getListing(long id) {
        requireId(id, "L'identifiant de l'annonce doit être positif.");
        return listings.findById(id).orElseThrow(() -> new EntityNotFoundException("Annonce introuvable."));
    }

    private static void validateRequestForListing(AdoptionRequest request, long listingId) {
        if (request.listingId() != listingId) throw new EntityNotFoundException("Demande d'adoption introuvable.");
    }

    private static void ensurePublisher(AdoptionListing listing, long ownerId) {
        if (listing.publisherId() != ownerId) throw ApiException.forbidden("Cette annonce ne vous appartient pas.");
    }

    private static void ensureAnimalOwner(Animal animal, long ownerId) {
        if (animal.ownerId() != ownerId) throw ApiException.forbidden("Cet animal n'appartient pas au propriétaire authentifié.");
    }

    private static void validateAnimalDetails(String animalName, String species, String breed, Integer age, Sex sex) {
        requireText(animalName, 80, "Le nom de l'animal est obligatoire ou trop long.");
        requireText(species, 30, "Le code espèce est obligatoire ou trop long.");
        requireText(breed, 30, "Le code race est obligatoire ou trop long.");
        if (age != null && age < 0) throw new ValidationException("L'âge ne peut pas être négatif.");
        if (sex == null) throw new ValidationException("Le sexe est obligatoire.");
    }

    private static void requireText(String value, int max, String message) {
        if (value == null || value.isBlank() || value.strip().length() > max) throw new ValidationException(message);
    }

    private static void requireIds(long first, long second) {
        requireId(first, "Les identifiants doivent être positifs.");
        requireId(second, "Les identifiants doivent être positifs.");
    }

    private static void requireIds(long first, long second, long third) {
        requireIds(first, second);
        requireId(third, "Les identifiants doivent être positifs.");
    }

    private static void requireId(long id, String message) {
        if (id <= 0) throw new ValidationException(message);
    }

    private <T> T inBusinessTransaction(java.util.function.Supplier<T> work) {
        try {
            return work.get();
        } catch (TransactionException failure) {
            if (failure.getOutcome() == TransactionException.Outcome.NOT_COMMITTED
                    && failure.getCause() instanceof BusinessException businessFailure) throw businessFailure;
            if (failure.getOutcome() == TransactionException.Outcome.NOT_COMMITTED
                    && failure.getCause() instanceof ApiException apiFailure) throw apiFailure;
            throw failure;
        }
    }
}

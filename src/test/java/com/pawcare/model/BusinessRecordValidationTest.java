package com.pawcare.model;

import com.pawcare.exception.ValidationException;
import com.pawcare.security.UserRole;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class BusinessRecordValidationTest {
    private static final LocalDate DAY = LocalDate.of(2026, 6, 15);
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 6, 15, 12, 0);

    @Test
    void rejectsNullRequiredColumnsAndAllowsNullableColumnsForNewRows() {
        assertThrows(NullPointerException.class, () -> new User(null, null, "Last", "a@b.c", "hash",
                null, UserRole.OWNER, true, null));
        assertThrows(NullPointerException.class, () -> new User(null, "First", "Last", "a@b.c", "hash",
                null, null, true, null));
        assertThrows(NullPointerException.class, () -> new VeterinarianProfile(null, "LIC-1", "General", null, true));
        assertThrows(NullPointerException.class, () -> new Animal(null, null, "Milo", "CAT", "EUROPEAN",
                null, Sex.UNKNOWN, null, true, null, null));
        assertThrows(NullPointerException.class, () -> new Animal(null, 1L, "Milo", "CAT", "EUROPEAN",
                null, null, null, true, null, null));
        assertThrows(NullPointerException.class, () -> new MedicalRecord(null, null, null, null, null, null));
        assertThrows(NullPointerException.class, () -> new Appointment(null, null, 2L, 3L, TIME,
                "Checkup", AppointmentStatus.PENDING, null, null, null));
        assertThrows(NullPointerException.class, () -> new Appointment(null, 1L, 2L, 3L, TIME,
                "Checkup", null, null, null, null));
        assertThrows(NullPointerException.class, () -> new Vaccination(null, 1L, 2L, "RABIES", "Rabies",
                null, null, null));
        assertThrows(NullPointerException.class, () -> new Treatment(null, 1L, 2L, null, null,
                "Diagnosis", null, null, null));
        assertThrows(NullPointerException.class, () -> new AdoptionListing(null, null, null, "Title", "Milo",
                "CAT", "EUROPEAN", null, Sex.UNKNOWN, "Description", "Tunis", null,
                AdoptionStatus.AVAILABLE, ModerationStatus.PENDING_REVIEW, null, null, null, null, null));
        assertThrows(NullPointerException.class, () -> new AdoptionListing(null, 1L, null, "Title", "Milo",
                "CAT", "EUROPEAN", null, null, "Description", "Tunis", null,
                AdoptionStatus.AVAILABLE, ModerationStatus.PENDING_REVIEW, null, null, null, null, null));
        assertThrows(NullPointerException.class, () -> new AdoptionListing(null, 1L, null, "Title", "Milo",
                "CAT", "EUROPEAN", null, Sex.UNKNOWN, "Description", "Tunis", null,
                null, ModerationStatus.PENDING_REVIEW, null, null, null, null, null));
        assertThrows(NullPointerException.class, () -> new AdoptionListing(null, 1L, null, "Title", "Milo",
                "CAT", "EUROPEAN", null, Sex.UNKNOWN, "Description", "Tunis", null,
                AdoptionStatus.AVAILABLE, null, null, null, null, null, null));
        assertThrows(NullPointerException.class, () -> new AdoptionRequest(null, null, 2L, "Motivation",
                AdoptionRequestStatus.PENDING, null, null, null));
        assertThrows(NullPointerException.class, () -> new AdoptionRequest(null, 1L, 2L, "Motivation",
                null, null, null, null));
        assertThrows(NullPointerException.class, () -> new LostFoundReport(null, null, ReportType.LOST, null,
                "CAT", "EUROPEAN", "Description", null, DAY, "Tunis", "+21600000000",
                ReportStatus.LOST, ModerationStatus.PENDING_REVIEW, null, null, null, null, null));
        assertThrows(NullPointerException.class, () -> new LostFoundReport(null, 1L, null, null, "CAT",
                "EUROPEAN", "Description", null, DAY, "Tunis", "+21600000000", ReportStatus.LOST,
                ModerationStatus.PENDING_REVIEW, null, null, null, null, null));
        assertThrows(NullPointerException.class, () -> new LostFoundReport(null, 1L, ReportType.LOST, null,
                "CAT", "EUROPEAN", "Description", null, DAY, "Tunis", "+21600000000", null,
                ModerationStatus.PENDING_REVIEW, null, null, null, null, null));
        assertThrows(NullPointerException.class, () -> new LostFoundReport(null, 1L, ReportType.LOST, null,
                "CAT", "EUROPEAN", "Description", null, DAY, "Tunis", "+21600000000", ReportStatus.LOST,
                null, null, null, null, null, null));

        Animal newAnimal = new Animal(null, 1L, "Milo", "CAT", "EUROPEAN", null,
                Sex.UNKNOWN, null, true, null, null);
        assertNull(newAnimal.id());
        assertNull(newAnimal.birthDate());
        assertNull(newAnimal.weightKg());
        assertNull(newAnimal.createdAt());
    }

    @Test
    void enforcesSqlNumericRules() {
        assertThrows(IllegalArgumentException.class, () -> new Animal(null, 1L, "Milo", "CAT", "EUROPEAN",
                null, Sex.UNKNOWN, BigDecimal.ZERO, true, null, null));
        assertThrows(IllegalArgumentException.class, () -> new Animal(null, 1L, "Milo", "CAT", "EUROPEAN",
                null, Sex.UNKNOWN, new BigDecimal("-0.01"), true, null, null));
        assertDoesNotThrow(() -> new Animal(null, 1L, "Milo", "CAT", "EUROPEAN", null,
                Sex.UNKNOWN, new BigDecimal("0.01"), true, null, null));

        assertThrows(IllegalArgumentException.class, () -> new AdoptionListing(null, 1L, null, "Title", "Milo",
                "CAT", "EUROPEAN", -1, Sex.UNKNOWN, "Description", "Tunis", null,
                AdoptionStatus.AVAILABLE, ModerationStatus.PENDING_REVIEW, null, null, null, null, null));
        assertDoesNotThrow(() -> new AdoptionListing(null, 1L, null, "Title", "Milo", "CAT", "EUROPEAN",
                0, Sex.UNKNOWN, "Description", "Tunis", null, AdoptionStatus.AVAILABLE,
                ModerationStatus.PENDING_REVIEW, null, null, null, null, null));
    }

    @Test
    void enforcesVaccinationDateOrdering() {
        assertThrows(IllegalArgumentException.class, () -> new Vaccination(null, 1L, 2L,
                "RABIES", "Rabies", DAY, DAY, null));
        assertThrows(IllegalArgumentException.class, () -> new Vaccination(null, 1L, 2L,
                "RABIES", "Rabies", DAY, DAY.minusDays(1), null));
        assertDoesNotThrow(() -> new Vaccination(null, 1L, 2L,
                "RABIES", "Rabies", DAY, DAY.plusDays(1), null));
        assertDoesNotThrow(() -> new Vaccination(null, 1L, 2L,
                "RABIES", "Rabies", DAY, null, null));
    }

    @Test
    void requiresReasonsForRejectedAppointmentsAndModeratedContent() {
        assertThrows(ValidationException.class, () -> new Appointment(null, 1L, 2L, 3L, TIME,
                "Checkup", AppointmentStatus.REJECTED, "  ", null, null));
        assertDoesNotThrow(() -> new Appointment(null, 1L, 2L, 3L, TIME,
                "Checkup", AppointmentStatus.REJECTED, "No availability", null, null));

        assertThrows(ValidationException.class, () -> new AdoptionListing(null, 1L, null, "Title", "Milo",
                "CAT", "EUROPEAN", null, Sex.UNKNOWN, "Description", "Tunis", null,
                AdoptionStatus.AVAILABLE, ModerationStatus.REJECTED, null, null, TIME, null, null));
        assertThrows(ValidationException.class, () -> new LostFoundReport(null, 1L, ReportType.LOST, null,
                "CAT", "EUROPEAN", "Description", null, DAY, "Tunis", "+21600000000",
                ReportStatus.LOST, ModerationStatus.REJECTED, "", null, TIME, null, null));
    }

    @Test
    void persistedRecordsRequireDatabaseGeneratedNotNullTimestamps() {
        assertThrows(NullPointerException.class, () -> new User(1L, "First", "Last", "a@b.c", "hash",
                null, UserRole.OWNER, true, null));
        assertThrows(NullPointerException.class, () -> new Animal(1L, 2L, "Milo", "CAT", "EUROPEAN",
                null, Sex.UNKNOWN, null, true, null, null));
        assertThrows(NullPointerException.class, () -> new MedicalRecord(1L, 2L, null, null, null, null));
        assertThrows(NullPointerException.class, () -> new Appointment(1L, 2L, 3L, 4L, TIME, "Checkup",
                AppointmentStatus.PENDING, null, null, TIME));
        assertThrows(NullPointerException.class, () -> new Treatment(1L, 2L, 3L, null, null,
                "Diagnosis", "Medication", null, null));
        assertThrows(NullPointerException.class, () -> new AdoptionListing(1L, 2L, null, "Title", "Milo",
                "CAT", "EUROPEAN", null, Sex.UNKNOWN, "Description", "Tunis", null,
                AdoptionStatus.AVAILABLE, ModerationStatus.PENDING_REVIEW, null, null, null, null, TIME));
        assertThrows(NullPointerException.class, () -> new AdoptionRequest(1L, 2L, 3L, "Motivation",
                AdoptionRequestStatus.PENDING, null, null, TIME));
        assertThrows(NullPointerException.class, () -> new LostFoundReport(1L, 2L, ReportType.LOST, null,
                "CAT", "EUROPEAN", "Description", null, DAY, "Tunis", "+21600000000", ReportStatus.LOST,
                ModerationStatus.PENDING_REVIEW, null, null, null, null, TIME));
    }
}

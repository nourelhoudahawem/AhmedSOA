package com.pawcare.api;

import com.pawcare.config.DatabaseConfig;
import com.pawcare.dao.AnimalDao;
import com.pawcare.dao.AppointmentDao;
import com.pawcare.dao.JdbcExecutor;
import com.pawcare.dao.MedicalRecordDao;
import com.pawcare.dao.VaccinationDao;
import com.pawcare.dao.VeterinarianProfileDao;
import com.pawcare.exception.ApiException;
import com.pawcare.exception.EntityNotFoundException;
import com.pawcare.exception.ValidationException;
import com.pawcare.model.Animal;
import com.pawcare.model.Appointment;
import com.pawcare.model.AppointmentStatus;
import com.pawcare.model.MedicalRecord;
import com.pawcare.model.Treatment;
import com.pawcare.model.Vaccination;
import com.pawcare.security.AuthFilter;
import com.pawcare.security.AuthenticatedUser;
import com.pawcare.security.UserRole;
import com.pawcare.service.AnimalService;
import com.pawcare.service.CatalogXmlService;
import com.pawcare.service.MediaStorageService;
import com.pawcare.service.MedicalRecordService;
import com.pawcare.service.TreatmentService;
import com.pawcare.service.VaccinationService;
import org.glassfish.jersey.media.multipart.FormDataContentDisposition;
import org.glassfish.jersey.media.multipart.FormDataParam;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/** REST endpoints for medical information scoped to an animal and its authorized care team. */
@Path("/animals/{animalId}")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public final class MedicalManagementResource {
    private final AnimalDao animals;
    private final AppointmentDao appointments;
    private final MedicalRecordDao medicalRecords;
    private final VeterinarianProfileDao veterinarianProfiles;
    private final MedicalRecordService medicalRecordService;
    private final VaccinationService vaccinationService;
    private final TreatmentService treatmentService;
    private final CatalogXmlService catalog;
    private final AnimalResource animalsApi;

    public MedicalManagementResource() {
        this(new JdbcExecutor(DatabaseConfig::getConnection), CatalogXmlService.getDefaultInstance(),
                new MediaStorageService());
    }

    public MedicalManagementResource(JdbcExecutor jdbc, CatalogXmlService catalog) {
        this(jdbc, catalog, null);
    }

    private MedicalManagementResource(JdbcExecutor jdbc, CatalogXmlService catalog, MediaStorageService mediaStorage) {
        Objects.requireNonNull(jdbc, "jdbc");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.animals = new AnimalDao(jdbc);
        this.appointments = new AppointmentDao(jdbc);
        this.medicalRecords = new MedicalRecordDao(jdbc);
        this.veterinarianProfiles = new VeterinarianProfileDao(jdbc);
        this.medicalRecordService = new MedicalRecordService(medicalRecords);
        this.vaccinationService = new VaccinationService(new VaccinationDao(jdbc));
        this.treatmentService = new TreatmentService(jdbc);
        this.animalsApi = new AnimalResource(new AnimalService(jdbc, catalog), mediaStorage);
    }

    @GET
    public AnimalResource.AnimalResponse getAnimal(@Context HttpServletRequest request,
                                                    @PathParam("animalId") long animalId) {
        return animalsApi.findById(request, animalId);
    }

    @PUT
    public AnimalResource.AnimalResponse updateAnimal(@Context HttpServletRequest request,
                                                       @PathParam("animalId") long animalId,
                                                       AnimalResource.AnimalRequest body) {
        return animalsApi.update(request, animalId, body);
    }

    @POST
    @Path("/photo")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    public AnimalResource.AnimalResponse uploadPhoto(@Context HttpServletRequest request,
                                                      @PathParam("animalId") long animalId,
                                                      @FormDataParam("photo") InputStream photo,
                                                      @FormDataParam("photo") FormDataContentDisposition disposition) {
        return animalsApi.uploadPhoto(request, animalId, photo, disposition);
    }

    @GET
    @Path("/photo")
    @Produces({"image/jpeg", "image/png"})
    public Response animalPhoto(@Context HttpServletRequest request, @PathParam("animalId") long animalId) {
        return animalsApi.photo(request, animalId);
    }

    @GET
    @Path("/medical-record")
    public MedicalRecordResponse getMedicalRecord(@Context HttpServletRequest request,
                                                   @PathParam("animalId") long animalId) {
        accessExistingCare(animalId, AuthFilter.getAuthenticatedUser(request), false);
        MedicalRecord record = findMedicalRecord(animalId);
        return MedicalRecordResponse.from(record);
    }

    /** Creates the initial record for an animal under the verified veterinarian care relationship. */
    @POST
    @Path("/medical-record")
    public Response createMedicalRecord(@Context HttpServletRequest request,
                                         @PathParam("animalId") long animalId,
                                         MedicalRecordRequest body) {
        requireBody(body);
        AuthenticatedUser identity = AuthFilter.getAuthenticatedUser(request);
        accessExistingCare(animalId, identity, true);
        if (!medicalRecordService.findByAnimalId(animalId).isEmpty()) {
            throw ApiException.conflict("Un dossier médical existe déjà pour cet animal.");
        }
        MedicalRecord created = call(() -> medicalRecordService.create(new MedicalRecord(null, animalId,
                body.allergies(), body.chronicConditions(), body.bloodGroup(), null)));
        return Response.status(Response.Status.CREATED).entity(MedicalRecordResponse.from(created)).build();
    }

    @PUT
    @Path("/medical-record")
    public MedicalRecordResponse updateMedicalRecord(@Context HttpServletRequest request,
                                                      @PathParam("animalId") long animalId,
                                                      MedicalRecordRequest body) {
        requireBody(body);
        accessExistingCare(animalId, AuthFilter.getAuthenticatedUser(request), true);
        MedicalRecord existing = findMedicalRecord(animalId);
        return call(() -> MedicalRecordResponse.from(medicalRecordService.update(new MedicalRecord(
                existing.id(), animalId, body.allergies(), body.chronicConditions(), body.bloodGroup(),
                existing.updatedAt()))));
    }

    @GET
    @Path("/vaccinations")
    public List<VaccinationResponse> getVaccinations(@Context HttpServletRequest request,
                                                      @PathParam("animalId") long animalId) {
        accessExistingCare(animalId, AuthFilter.getAuthenticatedUser(request), false);
        return vaccinationService.findByAnimalId(animalId).stream().map(VaccinationResponse::from).toList();
    }

    @POST
    @Path("/vaccinations")
    public Response createVaccination(@Context HttpServletRequest request,
                                      @PathParam("animalId") long animalId, VaccinationRequest body) {
        requireBody(body);
        AuthenticatedUser identity = AuthFilter.getAuthenticatedUser(request);
        Animal animal = accessExistingCare(animalId, identity, true);
        MedicalRecord record = findMedicalRecord(animalId);
        LocalDate administeredDate = parseDate(body.administeredDate(), "La date d'administration");
        LocalDate nextDueDate = optionalDate(body.nextDueDate());
        if (nextDueDate != null && !nextDueDate.isAfter(administeredDate)) {
            throw ApiException.badRequest("La date de rappel doit être postérieure à la date d'administration.");
        }
        if (!catalog.isValidVaccineForSpecies(animal.speciesCode(), body.vaccineCode())) {
            throw ApiException.badRequest("Le code vaccin n'est pas défini pour l'espèce de l'animal.");
        }
        Vaccination created = call(() -> vaccinationService.create(new Vaccination(null, record.id(),
                identity.userId(), body.vaccineCode(), body.vaccineName(), administeredDate, nextDueDate,
                body.batchNumber())));
        return Response.status(Response.Status.CREATED).entity(VaccinationResponse.from(created)).build();
    }

    @GET
    @Path("/treatments")
    public List<TreatmentResponse> getTreatments(@Context HttpServletRequest request,
                                                  @PathParam("animalId") long animalId) {
        accessExistingCare(animalId, AuthFilter.getAuthenticatedUser(request), false);
        MedicalRecord record = findMedicalRecord(animalId);
        return treatmentService.findByMedicalRecordId(record.id()).stream().map(TreatmentResponse::from).toList();
    }

    @POST
    @Path("/treatments")
    public Response createTreatment(@Context HttpServletRequest request,
                                    @PathParam("animalId") long animalId, TreatmentRequest body) {
        requireBody(body);
        AuthenticatedUser identity = AuthFilter.getAuthenticatedUser(request);
        Animal animal = accessExistingCare(animalId, identity, true);
        MedicalRecord record = findMedicalRecord(animalId);
        if (body.appointmentId() != null && identity.role() == UserRole.VETERINARIAN
                && appointments.findByVeterinarianId(identity.userId()).stream().noneMatch(appointment ->
                appointment.id().equals(body.appointmentId()) && appointment.animalId() == animal.id())) {
            throw ApiException.forbidden("Le rendez-vous n'est pas associé à ce vétérinaire et à cet animal.");
        }
        Treatment created = call(() -> treatmentService.create(new Treatment(null, record.id(), identity.userId(),
                body.appointmentId(), null, body.diagnosis(), body.medication(), body.dosage(), body.clinicalNotes())));
        return Response.status(Response.Status.CREATED).entity(TreatmentResponse.from(created)).build();
    }

    private Animal accessExistingCare(long animalId, AuthenticatedUser identity, boolean requireVeterinarian) {
        if (animalId <= 0) throw ApiException.badRequest("L'identifiant de l'animal doit être positif.");
        Animal animal = animals.findById(animalId)
                .orElseThrow(() -> ApiException.notFound("Animal introuvable."));

        if (identity.role() == UserRole.OWNER) {
            if (requireVeterinarian) {
                throw ApiException.forbidden("La modification du dossier médical est réservée au vétérinaire.");
            }
            if (animal.ownerId() != identity.userId()) {
                throw ApiException.forbidden("Cet animal n'appartient pas au propriétaire authentifié.");
            }
            return animal;
        }
        requireVeterinarianProfile(identity);

        boolean hasAppointment = appointments.findByVeterinarianId(identity.userId()).stream()
                .anyMatch(appointment -> appointment.animalId() == animalId
                        && (appointment.status() == AppointmentStatus.ACCEPTED
                        || appointment.status() == AppointmentStatus.COMPLETED));
        if (hasAppointment || hasRecordedCare(animalId, identity.userId())) return animal;
        throw ApiException.forbidden("Le vétérinaire ne dispose pas d'une prise en charge enregistrée pour cet animal.");
    }

    private void requireVeterinarianProfile(AuthenticatedUser identity) {
        if (identity.role() != UserRole.VETERINARIAN
                || veterinarianProfiles.findByUserId(identity.userId()).isEmpty()) {
            throw ApiException.forbidden("Cette opération médicale est réservée à un vétérinaire enregistré.");
        }
    }

    private boolean hasRecordedCare(long animalId, long veterinarianId) {
        if (vaccinationService.findByAnimalId(animalId).stream()
                .anyMatch(vaccination -> vaccination.veterinarianId() == veterinarianId)) return true;
        return medicalRecordService.findByAnimalId(animalId).stream().anyMatch(record ->
                treatmentService.findByMedicalRecordId(record.id()).stream()
                        .anyMatch(treatment -> treatment.veterinarianId() == veterinarianId));
    }

    private MedicalRecord findMedicalRecord(long animalId) {
        return medicalRecordService.findByAnimalId(animalId).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Dossier médical introuvable pour cet animal."));
    }

    private static void requireBody(Object body) {
        if (body == null) throw ApiException.badRequest("Le corps de la requête est obligatoire.");
    }

    private static LocalDate parseDate(String value, String label) {
        if (value == null || value.isBlank()) throw ApiException.badRequest(label + " est obligatoire.");
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException ex) {
            throw ApiException.badRequest(label + " doit respecter le format YYYY-MM-DD.");
        }
    }

    private static LocalDate optionalDate(String value) {
        return value == null || value.isBlank() ? null : parseDate(value, "La date de rappel");
    }

    private static <T> T call(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (ValidationException ex) {
            throw ApiException.badRequest(ex.getMessage());
        } catch (EntityNotFoundException ex) {
            throw ApiException.notFound(ex.getMessage());
        }
    }

    public record MedicalRecordRequest(String allergies, String chronicConditions, String bloodGroup) { }
    public record VaccinationRequest(String vaccineCode, String vaccineName, String administeredDate,
                                     String nextDueDate, String batchNumber) { }
    public record TreatmentRequest(Long appointmentId, String diagnosis, String medication,
                                   String dosage, String clinicalNotes) { }

    public record MedicalRecordResponse(Long id, Long animalId, String allergies, String chronicConditions,
                                        String bloodGroup, String updatedAt) {
        private static MedicalRecordResponse from(MedicalRecord record) {
            return new MedicalRecordResponse(record.id(), record.animalId(), record.allergies(),
                    record.chronicConditions(), record.bloodGroup(), record.updatedAt().toString());
        }
    }

    public record VaccinationResponse(Long id, Long medicalRecordId, Long veterinarianId, String vaccineCode,
                                      String vaccineName, String administeredDate, String nextDueDate,
                                      String batchNumber) {
        private static VaccinationResponse from(Vaccination vaccination) {
            return new VaccinationResponse(vaccination.id(), vaccination.medicalRecordId(),
                    vaccination.veterinarianId(), vaccination.vaccineCode(), vaccination.vaccineName(),
                    vaccination.administeredDate().toString(), vaccination.nextDueDate() == null ? null
                    : vaccination.nextDueDate().toString(), vaccination.batchNumber());
        }
    }

    public record TreatmentResponse(Long id, Long medicalRecordId, Long veterinarianId, Long appointmentId,
                                    String treatmentDate, String diagnosis, String medication, String dosage,
                                    String clinicalNotes) {
        private static TreatmentResponse from(Treatment treatment) {
            return new TreatmentResponse(treatment.id(), treatment.medicalRecordId(), treatment.veterinarianId(),
                    treatment.appointmentId(), treatment.treatmentDate().toString(), treatment.diagnosis(),
                    treatment.medication(), treatment.dosage(), treatment.clinicalNotes());
        }
    }
}

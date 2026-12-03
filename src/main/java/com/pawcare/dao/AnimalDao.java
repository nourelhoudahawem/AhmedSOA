package com.pawcare.dao;

import com.pawcare.model.Animal;
import com.pawcare.model.Sex;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** JDBC DAO for animals. Ownership and deletion eligibility are enforced by the service layer. */
public final class AnimalDao {
    private static final String ANIMAL_COLUMNS =
            "id, owner_id, name, species_code, breed_code, birth_date, sex, weight_kg, active, created_at";
    private static final String FIND_BY_ID = "SELECT " + ANIMAL_COLUMNS + " FROM animals WHERE id = ?";
    private static final String FIND_BY_ID_FOR_UPDATE = FIND_BY_ID + " FOR UPDATE";
    private static final String FIND_BY_OWNER =
            "SELECT " + ANIMAL_COLUMNS + " FROM animals WHERE owner_id = ?";
    private static final String FIND_BY_VETERINARIAN = """
            SELECT DISTINCT a.id, a.owner_id, a.name, a.species_code, a.breed_code, a.birth_date,
                            a.sex, a.weight_kg, a.active, a.created_at
            FROM animals a
            WHERE EXISTS (
                SELECT 1 FROM appointments ap
                WHERE ap.animal_id = a.id AND ap.veterinarian_id = ?
                  AND ap.status IN ('ACCEPTED', 'COMPLETED')
            ) OR EXISTS (
                SELECT 1 FROM medical_records mr
                JOIN vaccinations v ON v.medical_record_id = mr.id
                WHERE mr.animal_id = a.id AND v.veterinarian_id = ?
            ) OR EXISTS (
                SELECT 1 FROM medical_records mr
                JOIN treatments t ON t.medical_record_id = mr.id
                WHERE mr.animal_id = a.id AND t.veterinarian_id = ?
            )
            ORDER BY a.name, a.id
            """;
    private static final String INSERT_ANIMAL = """
            INSERT INTO animals (owner_id, name, species_code, breed_code, birth_date, sex, weight_kg, active)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;
    private static final String INSERT_ANIMAL_WITH_CREATED_AT = """
            INSERT INTO animals (owner_id, name, species_code, breed_code, birth_date, sex, weight_kg, active, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;
    private static final String UPDATE_ANIMAL = """
            UPDATE animals
            SET name = ?, species_code = ?, breed_code = ?, birth_date = ?, sex = ?, weight_kg = ?, active = ?
            WHERE id = ?
            """;
    private static final String DELETE_BY_ID = "DELETE FROM animals WHERE id = ?";
    private static final String TRANSFER_OWNER = "UPDATE animals SET owner_id = ? WHERE id = ? AND owner_id = ?";

    private final JdbcExecutor jdbc;

    public AnimalDao(JdbcExecutor jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /** Returns empty when the requested ID does not exist. */
    public Optional<Animal> findById(long id) {
        return jdbc.queryOne(FIND_BY_ID, statement -> statement.setLong(1, id), AnimalDao::mapAnimal);
    }

    /** Locks an animal row for an adoption workflow inside a shared transaction. */
    public Optional<Animal> findByIdForUpdate(long id) {
        if (!jdbc.isTransactionActive()) throw new IllegalStateException("findByIdForUpdate doit être appelé dans une transaction JDBC.");
        return jdbc.queryOne(FIND_BY_ID_FOR_UPDATE, statement -> statement.setLong(1, id), AnimalDao::mapAnimal);
    }

    /** Transfers ownership only when the expected previous owner still matches. */
    public boolean transferOwner(long animalId, long expectedOwnerId, long newOwnerId) {
        return jdbc.update(TRANSFER_OWNER, statement -> {
            statement.setLong(1, newOwnerId);
            statement.setLong(2, animalId);
            statement.setLong(3, expectedOwnerId);
        }) == 1;
    }

    /** Lists animals belonging to the supplied owner; access authorization is a service concern. */
    public List<Animal> findByOwnerId(long ownerId) {
        return jdbc.queryList(FIND_BY_OWNER, statement -> statement.setLong(1, ownerId), AnimalDao::mapAnimal);
    }

    /** Returns only animals with an existing assigned care relationship for this veterinarian. */
    public List<Animal> findByVeterinarianId(long veterinarianId) {
        return jdbc.queryList(FIND_BY_VETERINARIAN, statement -> {
            statement.setLong(1, veterinarianId);
            statement.setLong(2, veterinarianId);
            statement.setLong(3, veterinarianId);
        }, AnimalDao::mapAnimal);
    }

    /** Inserts an animal and reads back its generated ID and database timestamp. */
    public Animal create(Animal animal) {
        Objects.requireNonNull(animal, "animal");
        if (animal.id() != null) {
            throw new IllegalArgumentException("Un nouvel animal ne doit pas déjà avoir un id.");
        }

        return jdbc.inTransaction(connection -> {
            long id = insert(connection, animal);
            return findById(connection, id).orElseThrow(
                    () -> new SQLException("L'animal inséré est introuvable dans la transaction."));
        });
    }

    /**
     * Updates mutable animal fields only. ID, owner ID, and creation timestamp are preserved.
     * Ownership transfer uses a separate adoption workflow. Empty means the ID is absent.
     */
    public Optional<Animal> update(Animal animal) {
        Objects.requireNonNull(animal, "animal");
        if (animal.id() == null) {
            throw new IllegalArgumentException("Un animal doit avoir un id pour être modifié.");
        }

        return jdbc.inTransaction(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(UPDATE_ANIMAL)) {
                statement.setString(1, animal.name());
                statement.setString(2, animal.speciesCode());
                statement.setString(3, animal.breedCode());
                setNullableDate(statement, 4, animal.birthDate());
                statement.setString(5, animal.sex().name());
                setNullableDecimal(statement, 6, animal.weightKg());
                statement.setBoolean(7, animal.active());
                statement.setLong(8, animal.id());
                statement.executeUpdate();
            }
            // Read back to distinguish an unchanged row from an absent ID.
            return findById(connection, animal.id());
        });
    }

    /**
     * Physically deletes an animal. The service must enforce CU-03 ownership and conflict
     * checks first; MySQL cascades its medical record, restricts referenced appointments,
     * and clears an adoption listing's animal_id according to the declared foreign keys.
     */
    public boolean deleteById(long id) {
        return jdbc.update(DELETE_BY_ID, statement -> statement.setLong(1, id)) == 1;
    }

    private static long insert(Connection connection, Animal animal) throws SQLException {
        boolean includeCreatedAt = animal.createdAt() != null;
        String sql = includeCreatedAt ? INSERT_ANIMAL_WITH_CREATED_AT : INSERT_ANIMAL;
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, animal.ownerId());
            statement.setString(2, animal.name());
            statement.setString(3, animal.speciesCode());
            statement.setString(4, animal.breedCode());
            setNullableDate(statement, 5, animal.birthDate());
            statement.setString(6, animal.sex().name());
            setNullableDecimal(statement, 7, animal.weightKg());
            statement.setBoolean(8, animal.active());
            if (includeCreatedAt) {
                statement.setTimestamp(9, Timestamp.valueOf(animal.createdAt()));
            }
            if (statement.executeUpdate() != 1) {
                throw new SQLException("L'insertion de l'animal n'a pas créé exactement une ligne.");
            }
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("MySQL n'a pas retourné l'id généré pour l'animal.");
                }
                long id = keys.getLong(1);
                if (keys.wasNull()) {
                    throw new SQLException("MySQL a retourné un id animal nul.");
                }
                return id;
            }
        }
    }

    private static Optional<Animal> findById(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(FIND_BY_ID)) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? Optional.of(mapAnimal(resultSet)) : Optional.empty();
            }
        }
    }

    private static Animal mapAnimal(ResultSet resultSet) throws SQLException {
        try {
            long id = resultSet.getLong("id");
            if (resultSet.wasNull()) throw new SQLException("La ligne animals contient un id nul.");
            long ownerId = resultSet.getLong("owner_id");
            if (resultSet.wasNull()) throw new SQLException("La ligne animals contient un owner_id nul.");

            Date birthDate = resultSet.getDate("birth_date");
            java.math.BigDecimal weightKg = resultSet.getBigDecimal("weight_kg");
            boolean active = resultSet.getBoolean("active");
            if (resultSet.wasNull()) throw new SQLException("La ligne animals contient un active nul.");
            Timestamp createdAt = resultSet.getTimestamp("created_at");
            if (createdAt == null) throw new SQLException("La ligne animals contient un created_at nul.");

            Sex sex;
            try {
                sex = Sex.valueOf(resultSet.getString("sex"));
            } catch (IllegalArgumentException | NullPointerException ex) {
                throw new SQLException("La ligne animals contient un sexe invalide.", ex);
            }
            return new Animal(id, ownerId, resultSet.getString("name"), resultSet.getString("species_code"),
                    resultSet.getString("breed_code"), birthDate == null ? null : birthDate.toLocalDate(), sex,
                    weightKg, active, createdAt.toLocalDateTime(), null);
        } catch (NullPointerException | IllegalArgumentException ex) {
            throw new SQLException("La ligne animals ne respecte pas les champs obligatoires.", ex);
        }
    }

    private static void setNullableDate(PreparedStatement statement, int index, java.time.LocalDate value)
            throws SQLException {
        if (value == null) statement.setNull(index, Types.DATE);
        else statement.setDate(index, Date.valueOf(value));
    }

    private static void setNullableDecimal(PreparedStatement statement, int index, java.math.BigDecimal value)
            throws SQLException {
        if (value == null) statement.setNull(index, Types.DECIMAL);
        else statement.setBigDecimal(index, value);
    }
}

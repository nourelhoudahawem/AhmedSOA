package com.pawcare.dao;

import com.pawcare.exception.DataAccessException;
import com.pawcare.model.Animal;
import com.pawcare.model.Sex;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** JDBC proxy unit tests: these verify DAO behavior, not execution against MySQL. */
class AnimalDaoTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 2, 3, 4, 5, 6);
    private static final LocalDate BIRTH = LocalDate.of(2020, 7, 8);

    @Test
    void findByIdMapsEveryColumnAndBindsId() {
        FakeDb db = new FakeDb();
        db.rows.put(11L, row(11, 4, "Milo", "DOG", "MIXED", Date.valueOf(BIRTH), "MALE",
                new BigDecimal("12.40"), true, Timestamp.valueOf(CREATED)));

        Animal found = dao(db).findById(11).orElseThrow();

        assertEquals(new Animal(11L, 4L, "Milo", "DOG", "MIXED", BIRTH, Sex.MALE,
                new BigDecimal("12.40"), true, CREATED, null), found);
        assertEquals(11L, db.parameters.get(0).get(1));
        assertTrue(db.sql.get(0).contains("WHERE id = ?"));
        assertTrue(db.allPrepared);
    }

    @Test
    void nullableValuesMapAndBindAsSqlNull() {
        FakeDb db = new FakeDb();
        db.rows.put(12L, row(12, 4, "Luna", "CAT", "EUROPEAN", null, "UNKNOWN",
                null, false, Timestamp.valueOf(CREATED)));
        AnimalDao dao = dao(db);

        Animal found = dao.findById(12).orElseThrow();
        dao.update(found);

        assertNull(found.birthDate());
        assertNull(found.weightKg());
        assertNull(db.parameters.get(1).get(4));
        assertNull(db.parameters.get(1).get(6));
        assertTrue(db.sql.get(1).startsWith("UPDATE animals"));
    }

    @Test
    void findByIdReturnsEmptyWhenMissing() {
        assertTrue(dao(new FakeDb()).findById(99).isEmpty());
    }

    @Test
    void findByOwnerIdReturnsOnlyMatchingRowsAndBindsOwner() {
        FakeDb db = new FakeDb();
        db.rows.put(1L, row(1, 7, "A", "DOG", "X", null, "FEMALE", null, true, Timestamp.valueOf(CREATED)));
        db.rows.put(2L, row(2, 8, "B", "CAT", "Y", null, "UNKNOWN", null, true, Timestamp.valueOf(CREATED)));

        List<Animal> found = dao(db).findByOwnerId(7);

        assertEquals(1, found.size());
        assertEquals("A", found.get(0).name());
        assertEquals(7L, db.parameters.get(0).get(1));
        assertTrue(db.sql.get(0).contains("WHERE owner_id = ?"));
    }

    @Test
    void createReturnsGeneratedIdAndPersistedTimestamp() {
        FakeDb db = new FakeDb();
        Animal input = new Animal(null, 4L, "Milo", "DOG", "MIXED", BIRTH, Sex.MALE,
                new BigDecimal("12.40"), true, null, null);

        Animal created = dao(db).create(input);

        assertEquals(101L, created.id());
        assertEquals(CREATED, created.createdAt());
        assertEquals(4L, db.parameters.get(0).get(1));
        assertEquals(Date.valueOf(BIRTH), db.parameters.get(0).get(5));
        assertEquals("MALE", db.parameters.get(0).get(6));
        assertEquals(new BigDecimal("12.40"), db.parameters.get(0).get(7));
        assertTrue(db.sql.get(0).startsWith("INSERT INTO animals"));
        assertEquals(1, db.commits);
        assertTrue(db.connectionClosed.get());
        assertTrue(db.statementsClosed.get());
        assertTrue(db.resultSetsClosed.get());
    }

    @Test
    void updateChangesMutableFieldsButPreservesOwnerAndId() {
        FakeDb db = new FakeDb();
        db.rows.put(11L, row(11, 4, "Before", "DOG", "MIXED", null, "MALE", null, true,
                Timestamp.valueOf(CREATED)));
        Animal changes = new Animal(11L, 88L, "After", "CAT", "EUROPEAN", BIRTH, Sex.FEMALE,
                new BigDecimal("3.20"), false, CREATED.plusDays(2), null);

        Animal updated = dao(db).update(changes).orElseThrow();

        assertEquals(11L, updated.id());
        assertEquals(4L, updated.ownerId());
        assertEquals("After", updated.name());
        assertEquals(CREATED, updated.createdAt());
        assertFalse(db.sql.get(0).contains("owner_id ="));
        assertFalse(db.sql.get(0).contains("created_at ="));
        assertEquals(11L, db.parameters.get(0).get(8));
        assertTrue(dao(db).update(new Animal(999L, 4L, "Absent", "DOG", "X", null, Sex.UNKNOWN,
                null, true, CREATED, null)).isEmpty());
    }

    @Test
    void jdbcFailureIsWrappedAndResourcesAreClosed() {
        FakeDb db = new FakeDb();
        db.failQueries = true;

        DataAccessException error = assertThrows(DataAccessException.class, () -> dao(db).findById(3));

        assertEquals("Échec d'une requête JDBC.", error.getMessage());
        assertInstanceOf(SQLException.class, error.getCause());
        assertFalse(error.getMessage().contains("Milo"));
        assertTrue(db.connectionClosed.get());
        assertTrue(db.statementsClosed.get());
        assertTrue(db.resultSetsClosed.get());
    }

    @Test
    void deleteUsesPreparedStatementAndReturnsWhetherRowWasDeleted() {
        FakeDb db = new FakeDb();
        db.rows.put(11L, row(11, 4, "Milo", "DOG", "MIXED", null, "MALE", null, true,
                Timestamp.valueOf(CREATED)));

        assertTrue(dao(db).deleteById(11));
        assertEquals(11L, db.parameters.get(0).get(1));
        assertTrue(db.allPrepared);
    }

    private static AnimalDao dao(FakeDb db) {
        return new AnimalDao(new JdbcExecutor(db::connection));
    }

    private static LinkedHashMap<String, Object> row(long id, long ownerId, String name, String species,
            String breed, Date birthDate, String sex, BigDecimal weight, boolean active, Timestamp createdAt) {
        LinkedHashMap<String, Object> values = new LinkedHashMap<>();
        values.put("id", id);
        values.put("owner_id", ownerId);
        values.put("name", name);
        values.put("species_code", species);
        values.put("breed_code", breed);
        values.put("birth_date", birthDate);
        values.put("sex", sex);
        values.put("weight_kg", weight);
        values.put("active", active);
        values.put("created_at", createdAt);
        return values;
    }

    private static final class FakeDb {
        private final Map<Long, LinkedHashMap<String, Object>> rows = new LinkedHashMap<>();
        private final List<String> sql = new ArrayList<>();
        private final List<Map<Integer, Object>> parameters = new ArrayList<>();
        private final AtomicBoolean connectionClosed = new AtomicBoolean();
        private final AtomicBoolean statementsClosed = new AtomicBoolean(true);
        private final AtomicBoolean resultSetsClosed = new AtomicBoolean(true);
        private long nextId = 101;
        private boolean autoCommit = true;
        private boolean failQueries;
        private boolean allPrepared = true;
        private int commits;

        private Connection connection() {
            connectionClosed.set(false);
            return proxy(Connection.class, (method, args) -> switch (method) {
                case "prepareStatement" -> {
                    String query = (String) args[0];
                    sql.add(query);
                    statementsClosed.set(false);
                    yield statement(query);
                }
                case "createStatement" -> { allPrepared = false; throw new AssertionError("Expected PreparedStatement"); }
                case "getAutoCommit" -> autoCommit;
                case "setAutoCommit" -> { autoCommit = (boolean) args[0]; yield null; }
                case "commit" -> { commits++; yield null; }
                case "rollback", "close" -> { if (method.equals("close")) connectionClosed.set(true); yield null; }
                case "isClosed" -> connectionClosed.get();
                default -> defaultValue(methodReturn(method));
            });
        }

        private PreparedStatement statement(String query) {
            Map<Integer, Object> bound = new LinkedHashMap<>();
            parameters.add(bound);
            return proxy(PreparedStatement.class, (method, args) -> switch (method) {
                case "setLong", "setString", "setBoolean", "setDate", "setTimestamp", "setBigDecimal", "setNull" -> {
                    bound.put((Integer) args[0], method.equals("setNull") ? null : args[1]); yield null;
                }
                case "executeQuery" -> {
                    if (failQueries) throw new SQLException("planned failure");
                    yield resultSet(select(query, bound));
                }
                case "executeUpdate" -> execute(query, bound);
                case "getGeneratedKeys" -> resultSet(List.of(Map.of("generated", nextId - 1)));
                case "close" -> { statementsClosed.set(true); yield null; }
                default -> defaultValue(methodReturn(method));
            });
        }

        private int execute(String query, Map<Integer, Object> p) {
            if (query.startsWith("INSERT")) {
                long id = nextId++;
                Date date = (Date) p.get(5);
                rows.put(id, row(id, ((Number) p.get(1)).longValue(), (String) p.get(2), (String) p.get(3),
                        (String) p.get(4), date, (String) p.get(6), (BigDecimal) p.get(7), (Boolean) p.get(8),
                        Timestamp.valueOf(CREATED)));
                return 1;
            }
            if (query.startsWith("UPDATE")) {
                long id = ((Number) p.get(8)).longValue();
                LinkedHashMap<String, Object> row = rows.get(id);
                if (row == null) return 0;
                row.put("name", p.get(1)); row.put("species_code", p.get(2)); row.put("breed_code", p.get(3));
                row.put("birth_date", p.get(4)); row.put("sex", p.get(5)); row.put("weight_kg", p.get(6));
                row.put("active", p.get(7));
                return 1;
            }
            if (query.startsWith("DELETE")) return rows.remove(((Number) p.get(1)).longValue()) == null ? 0 : 1;
            throw new AssertionError("Unexpected update SQL: " + query);
        }

        private List<Map<String, Object>> select(String query, Map<Integer, Object> p) {
            if (query.contains("WHERE id = ?")) {
                Map<String, Object> value = rows.get(((Number) p.get(1)).longValue());
                return value == null ? List.of() : List.of(value);
            }
            if (query.contains("WHERE owner_id = ?")) {
                long owner = ((Number) p.get(1)).longValue();
                return rows.values().stream().filter(value -> ((Number) value.get("owner_id")).longValue() == owner)
                        .map(value -> (Map<String, Object>) value).toList();
            }
            throw new AssertionError("Unexpected query SQL: " + query);
        }

        private ResultSet resultSet(List<? extends Map<String, Object>> values) {
            resultSetsClosed.set(false);
            int[] index = {-1};
            boolean[] wasNull = {false};
            return proxy(ResultSet.class, (method, args) -> switch (method) {
                case "next" -> ++index[0] < values.size();
                case "getLong", "getBoolean" -> {
                    Object value = value(values.get(index[0]), args[0]);
                    wasNull[0] = value == null;
                    yield value == null ? (method.equals("getLong") ? 0L : false)
                            : (method.equals("getLong") ? ((Number) value).longValue() : value);
                }
                case "getString", "getDate", "getTimestamp", "getBigDecimal" -> {
                    Object value = value(values.get(index[0]), args[0]); wasNull[0] = value == null; yield value;
                }
                case "wasNull" -> wasNull[0];
                case "close" -> { resultSetsClosed.set(true); yield null; }
                default -> defaultValue(methodReturn(method));
            });
        }

        private Object value(Map<String, Object> row, Object column) {
            if (column instanceof Integer position) {
                return row.values().stream().skip(position - 1L).findFirst().orElse(null);
            }
            return row.get(column);
        }
    }

    private interface Handler { Object call(String method, Object[] args) throws Throwable; }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Handler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> handler.call(method.getName(), args));
    }

    private static Class<?> methodReturn(String methodName) {
        return switch (methodName) {
            default -> Object.class;
        };
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        if (type == char.class) return '\0';
        return null;
    }
}

package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.api.dto.ParentChildResponse;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The children-of-a-parent lookup backing the {@code students} array on login,
 * refresh and {@code GET /api/parent/children}.
 *
 * <p>Kept as native SQL rather than folded into JPA, per the migration brief's
 * Rule 5: the source is a hand-tuned {@code DB::table()} join written to avoid an
 * N+1 across four tables, and rewriting it as entity traversal would change both
 * the query plan and — because of the quirks below — the result set.
 *
 * <p><strong>Two behaviours inherited deliberately from the source query:</strong>
 * <ol>
 *   <li><b>Soft-deleted students are not excluded.</b> {@code DB::table('students')}
 *       bypasses Eloquent's {@code SoftDeletes} global scope, so a child with a
 *       non-null {@code deleted_at} still appears as long as {@code is_active} is
 *       true. Preserved rather than silently corrected — flagged as A17 / an open
 *       item, because tightening it would make children vanish from parents' apps
 *       and that is the owner's call, not mine.</li>
 *   <li><b>A student active in two classes yields duplicate rows.</b> The join to
 *       {@code class_student} is one-to-many with no {@code DISTINCT} or grouping.
 *       The unique constraint on {@code (class_id, student_id)} does not prevent a
 *       student being active in two <em>different</em> classes.</li>
 * </ol>
 */
@Repository
public class ParentChildQuery {

    /**
     * Column list, join order and predicates match
     * {@code ParentService::getParentChildren()} exactly.
     */
    private static final String SQL = """
            SELECT
                students.id                AS id,
                students.admission_number  AS admission_number,
                class_student.roll_number  AS roll_number,
                students.first_name        AS first_name,
                students.last_name         AS last_name,
                students.date_of_birth     AS date_of_birth,
                students.gender            AS gender,
                students.admission_date    AS admission_date,
                students.blood_group       AS blood_group,
                students.profile_photo     AS profile_photo,
                students.address           AS address,
                students.phone             AS phone,
                students.is_active         AS is_active,
                students.created_at        AS created_at,
                students.updated_at        AS updated_at,
                classes.id                 AS class_id,
                classes.name               AS class_name,
                classes.section            AS class_section,
                schools.id                 AS school_id,
                schools.name               AS school_name,
                CONCAT(students.first_name, ' ', students.last_name) AS full_name
            FROM parent_student
            JOIN students ON parent_student.student_id = students.id
            JOIN schools  ON students.school_id = schools.id
            LEFT JOIN class_student
                   ON students.id = class_student.student_id
                  AND class_student.is_active = 1
            LEFT JOIN classes ON class_student.class_id = classes.id
            WHERE parent_student.parent_id = :parentId
              AND students.is_active = 1
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ParentChildQuery(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<ParentChildResponse> findChildren(Long parentId) {
        return jdbcTemplate.query(SQL, new MapSqlParameterSource("parentId", parentId), ROW_MAPPER);
    }

    private static final RowMapper<ParentChildResponse> ROW_MAPPER = ParentChildQuery::mapRow;

    private static ParentChildResponse mapRow(ResultSet rs, int rowNum) throws SQLException {
        Long classId = getNullableLong(rs, "class_id");
        String className = rs.getString("class_name");
        String classSection = rs.getString("class_section");

        return new ParentChildResponse(
                rs.getLong("id"),
                rs.getString("admission_number"),
                getNullableInt(rs, "roll_number"),
                rs.getString("first_name"),
                rs.getString("last_name"),
                getLocalDate(rs, "date_of_birth"),
                rs.getString("gender"),
                getLocalDate(rs, "admission_date"),
                rs.getString("blood_group"),
                rs.getString("profile_photo"),
                rs.getString("address"),
                rs.getString("phone"),
                rs.getBoolean("is_active"),
                getInstant(rs, "created_at"),
                getInstant(rs, "updated_at"),
                classId,
                className,
                classSection,
                ParentChildResponse.classTitle(classId, className, classSection),
                rs.getLong("school_id"),
                rs.getString("school_name"),
                rs.getString("full_name"));
    }

    private static Long getNullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Integer getNullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static LocalDate getLocalDate(ResultSet rs, String column) throws SQLException {
        java.sql.Date value = rs.getDate(column);
        return value == null ? null : value.toLocalDate();
    }

    private static Instant getInstant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}

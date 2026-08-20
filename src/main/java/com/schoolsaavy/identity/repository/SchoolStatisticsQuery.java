package com.schoolsaavy.identity.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The four headline counts shown on the profile screen, from
 * {@code ProfileController::show()} and {@code getStatistics()}.
 *
 * <p>Native SQL rather than JPA for two reasons: {@code class_count} would
 * otherwise require the {@code ClassRoom} entity, which belongs to Module 3 and is
 * not worth half-building here; and the counts must reproduce the source's exact
 * (and inconsistent) filtering.
 *
 * <h2>Inconsistencies preserved from the source</h2>
 * The PHP counts are:
 * <pre>{@code
 * 'student_count' => Student::where('school_id', $school->id)->count(),
 * 'teacher_count' => Teacher::where('school_id', $school->id)->count(),
 * 'class_count'   => ClassRoom::where('school_id', $school->id)->count(),
 * 'parent_count'  => Parents::whereHas('students', fn($q) =>
 *                        $q->where('school_id', $school->id))->distinct()->count('id'),
 * }</pre>
 *
 * <ul>
 *   <li><strong>Soft-deleted rows are excluded</strong> from all four. These are
 *       Eloquent queries, so the {@code SoftDeletes} global scope applies —
 *       unlike the raw {@code DB::table()} join in {@code getParentChildren}
 *       (see {@link ParentChildQuery}). Hence the explicit
 *       {@code deleted_at IS NULL} predicates below.</li>
 *   <li><strong>{@code is_active} is NOT considered.</strong> Inactive students and
 *       teachers are still counted; only the soft-delete filter applies.</li>
 *   <li>The parent count is {@code DISTINCT} because a parent with two children at
 *       the school would otherwise be counted twice.</li>
 * </ul>
 */
@Repository
public class SchoolStatisticsQuery {

    private static final String STUDENT_COUNT = """
            SELECT COUNT(*) FROM students
            WHERE school_id = :schoolId AND deleted_at IS NULL
            """;

    private static final String TEACHER_COUNT = """
            SELECT COUNT(*) FROM teachers
            WHERE school_id = :schoolId AND deleted_at IS NULL
            """;

    private static final String CLASS_COUNT = """
            SELECT COUNT(*) FROM classes
            WHERE school_id = :schoolId AND deleted_at IS NULL
            """;

    /** DISTINCT: a parent with several children at the school counts once. */
    private static final String PARENT_COUNT = """
            SELECT COUNT(DISTINCT parents.id)
            FROM parents
            JOIN parent_student ON parent_student.parent_id = parents.id
            JOIN students       ON students.id = parent_student.student_id
            WHERE students.school_id = :schoolId
              AND parents.deleted_at IS NULL
              AND students.deleted_at IS NULL
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public SchoolStatisticsQuery(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * @return an insertion-ordered map matching the PHP array's key order:
     *         {@code student_count}, {@code teacher_count}, {@code class_count},
     *         {@code parent_count}
     */
    public Map<String, Long> forSchool(Long schoolId) {
        MapSqlParameterSource params = new MapSqlParameterSource("schoolId", schoolId);

        Map<String, Long> stats = new LinkedHashMap<>();
        stats.put("student_count", count(STUDENT_COUNT, params));
        stats.put("teacher_count", count(TEACHER_COUNT, params));
        stats.put("class_count", count(CLASS_COUNT, params));
        stats.put("parent_count", count(PARENT_COUNT, params));
        return stats;
    }

    private long count(String sql, MapSqlParameterSource params) {
        Long value = jdbcTemplate.queryForObject(sql, params, Long.class);
        return value == null ? 0L : value;
    }
}

package com.schoolsaavy.common.security;

/**
 * {@code @PreAuthorize} expressions for the role groups declared in the PHP route
 * files, so the strings are written once and stay greppable.
 *
 * <p>Mapping from the source middleware:
 * <table border="1">
 *   <caption>Route-group middleware to expression</caption>
 *   <tr><th>PHP</th><th>Expression</th></tr>
 *   <tr><td>{@code user.type:parent}</td><td>{@link #PARENT}</td></tr>
 *   <tr><td>{@code user.type:super_admin} / {@code super.admin}</td><td>{@link #SUPER_ADMIN}</td></tr>
 *   <tr><td>{@code user.type:teacher,admin}</td><td>{@link #TEACHER_OR_SCHOOL_ADMIN}</td></tr>
 * </table>
 */
public final class Roles {

    private Roles() {
    }

    public static final String SUPER_ADMIN = "hasRole('SUPER_ADMIN')";
    public static final String SCHOOL_ADMIN = "hasRole('SCHOOL_ADMIN')";
    public static final String TEACHER = "hasRole('TEACHER')";
    public static final String PARENT = "hasRole('PARENT')";

    /**
     * The teacher route group — <strong>a deliberate bug fix</strong> (D-005 / A1).
     *
     * <p>{@code routes/teacher.php} declares {@code 'user.type:teacher,admin'}, but
     * {@code CheckUserType::handle()} takes a single {@code string $userType} and
     * compares with {@code !==}. No user's {@code user_type} equals the literal
     * {@code "teacher,admin"}, so <strong>all 28 teacher endpoints return 403 to
     * every caller today</strong>.
     *
     * <p>The second role reads as {@code school_admin} because {@code admin} was
     * removed from the {@code users.user_type} enum by migration
     * {@code 2025_08_20_182413}, which rewrote those rows to {@code school_admin}.
     * Interpreting it any other way would leave the role naming nothing.
     *
     * <p>To restore strict bug-parity, change this constant to an expression that
     * matches no one.
     */
    public static final String TEACHER_OR_SCHOOL_ADMIN = "hasAnyRole('TEACHER', 'SCHOOL_ADMIN')";

    /** Admin-area routes: school staff, i.e. everyone except parents and super admins. */
    public static final String SCHOOL_STAFF = "hasAnyRole('SCHOOL_ADMIN', 'TEACHER')";
}

package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.domain.UserType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/**
 * {@code users}.
 *
 * <p>{@code @SQLRestriction("deleted_at IS NULL")} on {@link User} already
 * excludes soft-deleted rows from every query here, matching Eloquent's
 * {@code SoftDeletes} global scope.
 */
public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * The login lookup, matching {@code AuthService::login}:
     *
     * <pre>{@code
     * User::where('email', $credentials['email'])
     *     ->where('user_type', $credentials['user_type'])
     *     ->first();
     * }</pre>
     *
     * <p>{@code email} is unique, so the second predicate cannot select a
     * different row — but supplying the wrong {@code user_type} yields
     * "The provided credentials are incorrect." rather than a successful login.
     * That is part of the contract: clients send {@code user_type} on every login.
     */
    Optional<User> findByEmailAndUserType(String email, UserType userType);

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    /**
     * Loads a user with every role profile pre-fetched, so that building a
     * {@code UserResource}-equivalent response does not trigger a lazy-load
     * cascade outside a transaction.
     */
    @Query("""
           select u from User u
           left join fetch u.superAdmin
           left join fetch u.schoolAdmin sca
           left join fetch sca.school
           left join fetch u.teacher t
           left join fetch t.school
           left join fetch u.parent
           where u.id = :id
           """)
    Optional<User> findByIdWithProfiles(@Param("id") Long id);
}

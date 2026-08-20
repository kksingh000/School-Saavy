package com.schoolsaavy.importing.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.identity.domain.ParentProfile;
import com.schoolsaavy.identity.domain.ParentStudent;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.domain.UserType;
import com.schoolsaavy.identity.repository.ParentProfileRepository;
import com.schoolsaavy.identity.repository.ParentStudentRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Attaches parents to an imported student.
 *
 * <h2>No credential is ever generated, transmitted or logged</h2>
 * A new parent's account is created with a <b>random, discarded</b> password: 32
 * bytes from {@link SecureRandom}, encoded, hashed, and never held anywhere. It is
 * not written to the response, the import summary, the log, or an email. Nobody —
 * including whoever ran the import — can sign in as that parent.
 *
 * <p>The parent gets in through the existing password-reset flow, using the email
 * address the school supplied. That is the same path a parent who forgot their
 * password already takes, so it needs no new mechanism and no new attack surface.
 *
 * <p>This is the point on which the work was previously deferred (A55): the risk
 * was never the linking, it was inventing a credential-delivery scheme inside a
 * spreadsheet import. Not inventing one resolves it.
 *
 * <h2>Matching an existing parent</h2>
 * A parent with two children in the school appears on two rows. The email is the
 * identity: an existing user with that address is <b>reused</b>, not duplicated,
 * and simply gains another guardian link.
 *
 * <p>If that address belongs to a user who is <em>not</em> a parent — a teacher,
 * say — the row is rejected rather than silently converting their account or
 * attaching a child to it.
 */
@Service
public class ParentLinker {

    private static final Logger log = LoggerFactory.getLogger(ParentLinker.class);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final ParentProfileRepository parents;
    private final ParentStudentRepository guardianLinks;
    private final PasswordEncoder passwordEncoder;

    public ParentLinker(UserRepository users,
                        ParentProfileRepository parents,
                        ParentStudentRepository guardianLinks,
                        PasswordEncoder passwordEncoder) {
        this.users = users;
        this.parents = parents;
        this.guardianLinks = guardianLinks;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Links every parent block on a row to the student.
     *
     * <p>The first block becomes the primary guardian, matching the template's
     * father/mother/guardian ordering — the source has no notion of primacy at
     * all, and something has to be the contact of record.
     *
     * @return how many guardian links were created
     */
    public int link(Student student, StudentImportRow row) {
        List<StudentImportRow.ParentBlock> blocks = row.parents();
        int linked = 0;

        for (StudentImportRow.ParentBlock block : blocks) {
            User user = findOrCreateUser(block);
            ParentProfile profile = findOrCreateProfile(user, block);

            if (attach(student, profile, block, linked == 0)) {
                linked++;
            }
        }
        return linked;
    }

    /**
     * Finds the parent's user account by email, or creates one.
     *
     * <p>Email is compared lower-cased — {@code StudentImportRow} normalises it on
     * parse — so casing differences do not create a second account for the same
     * person.
     */
    private User findOrCreateUser(StudentImportRow.ParentBlock block) {
        String email = block.email().toLowerCase(Locale.ROOT);

        var existing = users.findByEmail(email);
        if (existing.isPresent()) {
            User user = existing.get();

            if (user.getUserType() != UserType.PARENT) {
                // Converting a teacher's account into a parent's, or attaching a
                // child to it, is not something an import should do quietly.
                throw new ApiExceptions.BusinessRule(
                        "The email " + email + " already belongs to a "
                                + user.getUserType().getValue() + " account");
            }
            return user;
        }

        // Random and immediately discarded — see the class comment. The parent
        // signs in through password reset, never through a credential we minted.
        byte[] entropy = new byte[32];
        RANDOM.nextBytes(entropy);
        String unusable = Base64.getEncoder().encodeToString(entropy);

        User user = new User(block.name(), email, UserType.PARENT,
                passwordEncoder.encode(unusable));

        log.info("Created parent account for {} via import; password reset required", email);
        return users.save(user);
    }

    private ParentProfile findOrCreateProfile(User user, StudentImportRow.ParentBlock block) {
        return parents.findByUserId(user.getId()).orElseGet(() -> {
            ParentProfile profile = new ParentProfile();
            profile.setUser(user);
            profile.setPhone(block.phone());
            profile.setOccupation(block.occupation());
            profile.setAddress(block.address());
            profile.setRelationship(block.relationship());
            return parents.save(profile);
        });
    }

    /**
     * Attaches the parent to the student, if they are not already attached.
     *
     * @return whether a new link was created
     */
    private boolean attach(Student student, ParentProfile profile,
                           StudentImportRow.ParentBlock block, boolean primary) {

        boolean alreadyLinked = guardianLinks.findByStudentId(student.getId()).stream()
                .anyMatch(existing -> existing.getParent().getId().equals(profile.getId()));

        if (alreadyLinked) {
            return false;
        }

        ParentStudent link = new ParentStudent();
        link.setParent(profile);
        link.setStudent(student);
        link.setRelationship(block.relationship());
        link.setPrimary(primary);

        guardianLinks.save(link);
        return true;
    }
}

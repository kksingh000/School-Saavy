package com.schoolsaavy.communication.service;

import com.schoolsaavy.communication.domain.Notification;
import com.schoolsaavy.communication.domain.NotificationTarget;
import com.schoolsaavy.communication.repository.NotificationAudienceRepository;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pins who receives a notification.
 *
 * <p>Getting this wrong is expensive in both directions: missing people means a
 * fee reminder never arrives, and over-reaching means one school's parents get
 * another school's messages.
 */
class NotificationAudienceResolverTest {

    private static final long SCHOOL_ID = 7L;

    private NotificationAudienceRepository audience;
    private NotificationAudienceResolver resolver;
    private School school;

    @BeforeEach
    void setUp() {
        audience = mock(NotificationAudienceRepository.class);
        resolver = new NotificationAudienceResolver(audience);

        school = mock(School.class);
        when(school.getId()).thenReturn(SCHOOL_ID);
    }

    /**
     * Builds a stub user.
     *
     * <p>Uses {@code doReturn(...).when(...)} rather than {@code when(...).thenReturn(...)}
     * because this helper is called from inside another stubbing's argument list.
     * The {@code when(mock.call())} form opens a stubbing that Mockito then sees as
     * unfinished; the {@code doReturn} form does not.
     */
    private static User user(long id) {
        User u = mock(User.class);
        doReturn(id).when(u).getId();
        return u;
    }

    private Notification notification(NotificationTarget target,
                                      List<Long> userIds, List<Long> classIds) {
        Notification n = new Notification();
        n.setId(1L);
        n.setSchool(school);
        n.setTargetType(target);
        n.setTargetIds(userIds);
        n.setTargetClasses(classIds);
        return n;
    }

    @Nested
    @DisplayName("Target routing")
    class Routing {

        @Test
        @DisplayName("all_parents asks only for parents")
        void allParents() {
            var parents = List.of(user(1), user(2));
            when(audience.findActiveParentsForSchool(SCHOOL_ID)).thenReturn(parents);

            assertThat(resolver.resolve(notification(NotificationTarget.ALL_PARENTS, null, null)))
                    .hasSize(2);
            verify(audience, never()).findActiveTeachersForSchool(anyLong());
        }

        @Test
        @DisplayName("all_teachers asks only for teachers")
        void allTeachers() {
            var teachers = List.of(user(3));
            when(audience.findActiveTeachersForSchool(SCHOOL_ID)).thenReturn(teachers);

            assertThat(resolver.resolve(notification(NotificationTarget.ALL_TEACHERS, null, null)))
                    .hasSize(1);
            verify(audience, never()).findActiveParentsForSchool(anyLong());
        }

        @Test
        @DisplayName("class_parents passes both the school and the class ids")
        void classParentsIsSchoolScoped() {
            var classIds = List.of(11L, 12L);
            var parents = List.of(user(1));
            when(audience.findActiveParentsForClasses(eq(SCHOOL_ID), any())).thenReturn(parents);

            resolver.resolve(notification(NotificationTarget.CLASS_PARENTS, null, classIds));

            // A32: the source accepts a school id here and never uses it.
            verify(audience).findActiveParentsForClasses(SCHOOL_ID, classIds);
        }

        @Test
        @DisplayName("specific_users resolves by id, scoped to the school")
        void specificUsers() {
            var ids = List.of(5L, 6L);
            var users = List.of(user(5), user(6));
            when(audience.findActiveUsersInSchool(eq(SCHOOL_ID), any())).thenReturn(users);

            assertThat(resolver.resolve(notification(NotificationTarget.SPECIFIC_USERS, ids, null)))
                    .hasSize(2);
            verify(audience).findActiveUsersInSchool(SCHOOL_ID, ids);
        }

        @Test
        @DisplayName("the internal 'parent' target resolves by id like specific_users")
        void internalParentTarget() {
            // 15 listeners in the source write target_type => 'parent'.
            var ids = List.of(9L);
            var users = List.of(user(9));
            when(audience.findActiveUsersInSchool(eq(SCHOOL_ID), any())).thenReturn(users);

            assertThat(resolver.resolve(notification(NotificationTarget.PARENT, ids, null)))
                    .hasSize(1);
        }

        @Test
        @DisplayName("all_school_users unions parents and teachers")
        void allSchoolUsers() {
            var parents = List.of(user(1));
            var teachers = List.of(user(2));
            when(audience.findActiveParentsForSchool(SCHOOL_ID)).thenReturn(parents);
            when(audience.findActiveTeachersForSchool(SCHOOL_ID)).thenReturn(teachers);

            assertThat(resolver.resolve(
                    notification(NotificationTarget.ALL_SCHOOL_USERS, null, null))).hasSize(2);
        }
    }

    @Nested
    @DisplayName("A34 — de-duplication")
    class Deduplication {

        @Test
        @DisplayName("someone who is both a parent and a teacher is notified once")
        void noDoubleDelivery() {
            // Every mock is built before any stubbing opens — see the note on user().
            User both = user(1);
            var parents = List.of(both, user(2));
            var teachers = List.of(both, user(3));
            when(audience.findActiveParentsForSchool(SCHOOL_ID)).thenReturn(parents);
            when(audience.findActiveTeachersForSchool(SCHOOL_ID)).thenReturn(teachers);

            var recipients = resolver.resolve(
                    notification(NotificationTarget.ALL_SCHOOL_USERS, null, null));

            assertThat(recipients)
                    .as("the source's array_merge would return four, notifying user 1 twice")
                    .hasSize(3);
            assertThat(recipients.stream().map(User::getId)).containsExactly(1L, 2L, 3L);
        }
    }

    @Nested
    @DisplayName("Missing targeting data")
    class MissingData {

        @Test
        @DisplayName("class_parents with null target_classes resolves to nobody, not a 500")
        void nullClassIds() {
            var result = resolver.resolve(
                    notification(NotificationTarget.CLASS_PARENTS, null, null));

            // The source passes null into a method typed `array $classIds`,
            // which is a PHP TypeError and a 500.
            assertThat(result).isEmpty();
            verifyNoInteractions(audience);
        }

        @Test
        @DisplayName("class_parents with an empty class list resolves to nobody")
        void emptyClassIds() {
            assertThat(resolver.resolve(
                    notification(NotificationTarget.CLASS_PARENTS, null, List.of()))).isEmpty();
        }

        @Test
        @DisplayName("specific_users with no ids resolves to nobody")
        void noUserIds() {
            assertThat(resolver.resolve(
                    notification(NotificationTarget.SPECIFIC_USERS, null, null))).isEmpty();
            verifyNoInteractions(audience);
        }

        @Test
        @DisplayName("a notification with no target type resolves to nobody")
        void nullTarget() {
            assertThat(resolver.resolve(notification(null, null, null))).isEmpty();
            verifyNoInteractions(audience);
        }

        @Test
        @DisplayName("an audience query returning nothing yields an empty list")
        void nobodyMatches() {
            when(audience.findActiveParentsForSchool(SCHOOL_ID)).thenReturn(List.of());

            assertThat(resolver.resolve(
                    notification(NotificationTarget.ALL_PARENTS, null, null))).isEmpty();
        }
    }
}

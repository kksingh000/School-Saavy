package com.schoolsaavy.platform.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the derivation rules of {@code TrackActivity} — the module name, action
 * and description written into every audit row.
 */
class ActivityTrackingInterceptorTest {

    @Nested
    @DisplayName("Skip rules")
    class SkipRules {

        @ParameterizedTest(name = "skips \"{0}\"")
        @ValueSource(strings = {
                "api/activity-logs",
                "api/activity-logs/export",
                "api/dashboard",
                "api/dashboard/fee-analytics",   // substring match, not prefix
                "api/statistics",
                "api/csrf-cookie",
                "sanctum/csrf-cookie",
        })
        @DisplayName("suppresses the five skip fragments, matched as substrings")
        void skipped(String path) {
            assertThat(ActivityTrackingInterceptor.shouldSkip(path)).isTrue();
        }

        @ParameterizedTest(name = "records \"{0}\"")
        @ValueSource(strings = {
                "api/students",
                "api/school-settings/branding",
                "api/assessments/12/results",
                "api/fee-management/payments",
        })
        @DisplayName("records everything else")
        void notSkipped(String path) {
            assertThat(ActivityTrackingInterceptor.shouldSkip(path)).isFalse();
        }

        @Test
        @DisplayName("fragments are matched literally, so 'api/statistics' does not cover 'api/profile/statistics'")
        void substringMatchIsNarrowerThanItLooks() {
            // The skip list reads like a list of topics, but str_contains matches
            // the literal fragment "api/statistics" — which is not a substring of
            // "api/profile/statistics". Any other statistics endpoint is still
            // tracked.
            assertThat(ActivityTrackingInterceptor.shouldSkip("api/profile/statistics")).isFalse();
            assertThat(ActivityTrackingInterceptor.shouldSkip("api/statistics")).isTrue();
        }

        @Test
        @DisplayName("but nested paths under a skipped prefix ARE suppressed")
        void nestedPathsUnderPrefixAreSkipped() {
            // Here the fragment genuinely is a substring, so the whole subtree is
            // excluded from the audit trail.
            assertThat(ActivityTrackingInterceptor.shouldSkip("api/dashboard/attendance-graph")).isTrue();
            assertThat(ActivityTrackingInterceptor.shouldSkip("api/activity-logs/export")).isTrue();
        }
    }

    @Nested
    @DisplayName("Module name derivation")
    class ModuleName {

        @ParameterizedTest(name = "\"{0}\" -> \"{1}\"")
        @CsvSource({
                "api/students,                    Students",
                "api/students/5,                  Students",
                "api/school-settings/branding,    School Settings",
                "api/fee-management/payments,     Fee Management",
                "api/assessment-types,            Assessment Types",
                "api/admin/menus,                 Admin",
        })
        @DisplayName("takes the second path segment, humanised and title-cased")
        void derivesModule(String path, String expected) {
            assertThat(ActivityTrackingInterceptor.moduleFor(path)).isEqualTo(expected);
        }

        @Test
        @DisplayName("falls back to 'System' when there is no second segment")
        void fallsBackToSystem() {
            assertThat(ActivityTrackingInterceptor.moduleFor("api")).isEqualTo("System");
            assertThat(ActivityTrackingInterceptor.moduleFor("")).isEqualTo("System");
        }
    }

    @Nested
    @DisplayName("Action and description")
    class ActionAndDescription {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource({
                "POST,   create",
                "PUT,    update",
                "PATCH,  update",
                "DELETE, delete",
                "GET,    action",
        })
        void derivesAction(String method, String expected) {
            assertThat(ActivityTrackingInterceptor.actionFor(method)).isEqualTo(expected);
        }

        @ParameterizedTest(name = "{0} Students -> \"{1}\"")
        @CsvSource({
                "POST,   Created Students",
                "PUT,    Updated Students",
                "PATCH,  Updated Students",
                "DELETE, Deleted Students",
                "GET,    Modified Students",
        })
        void derivesDescription(String method, String expected) {
            assertThat(ActivityTrackingInterceptor.descriptionFor(method, "Students"))
                    .isEqualTo(expected);
        }
    }
}

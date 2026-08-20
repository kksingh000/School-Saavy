package com.schoolsaavy.promotion.service;

import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.promotion.domain.PromotionCriteria;
import com.schoolsaavy.promotion.repository.PromotionCriteriaRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins the validation that stops unusable promotion criteria being saved.
 *
 * <p>The source accepts weightings summing to anything and thresholds outside
 * 0–100 (A44), which produces evaluations nobody can explain — a student failing a
 * 150% overall requirement, say. Refusing at configuration time is far kinder than
 * discovering it in a batch run across a whole school.
 */
class PromotionCriteriaValidationTest {

    private static final long SCHOOL_ID = 7L;
    private static final long CLASS_ID = 11L;
    private static final long YEAR_ID = 3L;

    private PromotionCriteriaService service;
    private PromotionCriteriaRepository criteria;

    @BeforeEach
    void setUp() {
        criteria = mock(PromotionCriteriaRepository.class);
        ClassRoomRepository classes = mock(ClassRoomRepository.class);
        AcademicYearRepository years = mock(AcademicYearRepository.class);
        SchoolRepository schools = mock(SchoolRepository.class);

        School school = mock(School.class);
        doReturn(SCHOOL_ID).when(school).getId();

        AcademicYear year = mock(AcademicYear.class);
        doReturn(YEAR_ID).when(year).getId();
        doReturn(school).when(year).getSchool();

        ClassRoom classRoom = mock(ClassRoom.class);
        doReturn(CLASS_ID).when(classRoom).getId();
        doReturn("5").when(classRoom).getName();
        doReturn(school).when(classRoom).getSchool();

        when(years.findById(YEAR_ID)).thenReturn(Optional.of(year));
        when(classes.findByIdAndSchoolId(CLASS_ID, SCHOOL_ID)).thenReturn(Optional.of(classRoom));
        when(schools.getReferenceById(SCHOOL_ID)).thenReturn(school);
        when(criteria.findForClass(SCHOOL_ID, CLASS_ID, YEAR_ID)).thenReturn(Optional.empty());
        when(criteria.save(any(PromotionCriteria.class)))
                .thenAnswer(invocation -> {
                    PromotionCriteria saved = invocation.getArgument(0);
                    saved.setSchool(school);
                    saved.setFromClass(classRoom);
                    saved.setAcademicYear(year);
                    return saved;
                });

        service = new PromotionCriteriaService(criteria, classes, years, schools);
        TenantContext.set(new TenantContext.Scope(SCHOOL_ID, null, null, null));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private static PromotionCriteriaService.CriteriaInput input(
            Map<String, BigDecimal> weightings, BigDecimal attendance) {

        return new PromotionCriteriaService.CriteriaInput(
                CLASS_ID, null, YEAR_ID,
                attendance, null, null, null,
                weightings, null, null, null, null, null, null, null, null);
    }

    private static Map<String, BigDecimal> weightings(String attendance,
                                                      String assignments,
                                                      String assessments) {
        Map<String, BigDecimal> map = new LinkedHashMap<>();
        map.put("attendance", new BigDecimal(attendance));
        map.put("assignments", new BigDecimal(assignments));
        map.put("assessments", new BigDecimal(assessments));
        return map;
    }

    @Nested
    @DisplayName("A44 — weightings must sum to 100")
    class Weightings {

        @Test
        @DisplayName("weightings summing to 100 are accepted")
        void validWeightings() {
            assertThatCode(() -> service.save(input(weightings("20", "40", "40"), null)))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("weightings summing to 150 are refused")
        void oversum() {
            assertThatThrownBy(() -> service.save(input(weightings("50", "50", "50"), null)))
                    .isInstanceOf(ApiExceptions.Validation.class)
                    .hasMessageContaining("add up to 100")
                    .hasMessageContaining("150");
        }

        @Test
        @DisplayName("weightings summing to 50 are refused")
        void undersum() {
            assertThatThrownBy(() -> service.save(input(weightings("10", "20", "20"), null)))
                    .isInstanceOf(ApiExceptions.Validation.class)
                    .hasMessageContaining("add up to 100");
        }

        @Test
        @DisplayName("a negative weighting is refused")
        void negativeWeighting() {
            assertThatThrownBy(() -> service.save(input(weightings("-10", "60", "50"), null)))
                    .isInstanceOf(ApiExceptions.Validation.class)
                    .hasMessageContaining("at least 0");
        }

        @Test
        @DisplayName("omitting weightings entirely is fine — the defaults apply")
        void noWeightings() {
            assertThatCode(() -> service.save(input(null, null))).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("an empty weightings map falls back to the defaults")
        void emptyWeightings() {
            assertThatCode(() -> service.save(input(new LinkedHashMap<>(), null)))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("Thresholds must be percentages")
    class Thresholds {

        @Test
        @DisplayName("a threshold above 100 is refused")
        void tooHigh() {
            assertThatThrownBy(() -> service.save(input(null, new BigDecimal("150"))))
                    .isInstanceOf(ApiExceptions.Validation.class)
                    .hasMessageContaining("between 0 and 100");
        }

        @Test
        @DisplayName("a negative threshold is refused")
        void negative() {
            assertThatThrownBy(() -> service.save(input(null, new BigDecimal("-1"))))
                    .isInstanceOf(ApiExceptions.Validation.class)
                    .hasMessageContaining("between 0 and 100");
        }

        @Test
        @DisplayName("the boundaries are accepted")
        void boundaries() {
            assertThatCode(() -> service.save(input(null, BigDecimal.ZERO)))
                    .doesNotThrowAnyException();
            assertThatCode(() -> service.save(input(null, new BigDecimal("100"))))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("omitting a threshold leaves the column default")
        void omitted() {
            assertThatCode(() -> service.save(input(null, null))).doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("The response surfaces an existing misconfiguration")
    class Surfacing {

        @Test
        @DisplayName("weightages_sum_to_100 reports true for valid weightings")
        void reportsValid() {
            var saved = service.save(input(weightings("20", "40", "40"), null));

            assertThat(saved.weightagesSumTo100()).isTrue();
        }

        @Test
        @DisplayName("a row already in the database with bad weightings reports false")
        void reportsInvalidExisting() {
            // Validation stops new bad rows; rows written by the PHP application
            // before cutover still need to be visible as wrong.
            PromotionCriteria existing = new PromotionCriteria();
            existing.setPromotionWeightages(weightings("50", "50", "50"));

            assertThat(existing.weightings().sumsTo100()).isFalse();
        }
    }
}

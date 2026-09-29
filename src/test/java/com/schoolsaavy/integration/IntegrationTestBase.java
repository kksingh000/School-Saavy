package com.schoolsaavy.integration;

import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Boots the whole application against a real database and drives it over HTTP.
 *
 * <h2>What this proves that nothing else did</h2>
 * Until now, not one line of persistence or web wiring in this migration had
 * ever executed. 624 tests covered pure logic and serialisation; every
 * repository, every controller and every JPQL query was unexercised. This
 * closes that: the Spring context starts, Hibernate builds a schema from the
 * mappings, the repositories run their queries, and the endpoints answer real
 * requests through the real security filter chain.
 *
 * <p>Concretely, it catches:
 * <ul>
 *   <li><b>Broken JPQL</b> — a query referencing a field that does not exist
 *       fails at {@code SessionFactory} build time, so the context will not
 *       start at all.</li>
 *   <li><b>Bean wiring</b> — a missing dependency, an ambiguous candidate, a
 *       required property with no value.</li>
 *   <li><b>Security</b> — whether a route is actually protected, rather than
 *       whether it was annotated.</li>
 *   <li><b>Serialisation of real entities</b>, including lazy associations,
 *       which is where {@code LazyInitializationException} lives.</li>
 * </ul>
 *
 * <h2>What it does NOT prove — read this before trusting a green run</h2>
 * <b>H2 in MySQL mode is not MySQL.</b> Specifically unverified here:
 * <ul>
 *   <li><b>The real schema.</b> Hibernate generates H2's schema <i>from the
 *       mappings</i>, so by construction they agree. Whether they match the
 *       production MySQL schema is a different question, answered by the static
 *       cross-checks in {@code com.schoolsaavy.schema} which read the baseline
 *       SQL directly. Neither replaces {@code ddl-auto: validate} against a
 *       restored production dump.</li>
 *   <li><b>The four native queries.</b> {@code nativeQuery = true} in
 *       {@code AcademicYearRepository}, {@code SubjectRepository},
 *       {@code AssignmentRepository} and {@code AttendanceRepository} is MySQL
 *       SQL; H2 may accept it, reject it, or — worst — accept it and mean
 *       something slightly different.</li>
 *   <li><b>Collation and case sensitivity.</b> MySQL's default collation is
 *       case-insensitive, which the source depends on in at least one place
 *       (the reminder commands compare {@code 'pending'} against a stored
 *       {@code 'Pending'}).</li>
 *   <li><b>ENUM column constraints.</b> H2 stores these as VARCHAR, so a value
 *       outside the enum list is accepted here and rejected by MySQL — the exact
 *       failure mode of defect A64.</li>
 *   <li><b>Locking, isolation and concurrency.</b> {@code PESSIMISTIC_WRITE} in
 *       the payment path behaves differently on an in-memory database.</li>
 * </ul>
 *
 * <p>So: a green run here means <i>the application works</i>. It does not mean
 * <i>the application works against production</i>.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@Tag("integration")
// Each test runs in a transaction that is rolled back afterwards, so tests
// cannot see each other's writes and order does not matter.
@Transactional
public abstract class IntegrationTestBase {

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper objectMapper;

    /** Serialises a request body without each test importing Jackson. */
    protected String json(Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}

package com.schoolsaavy.importing.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One row of a student-import CSV, parsed and validated.
 *
 * <p>Pure: no database, no file handling. A row either yields a valid record or a
 * list of what is wrong with it, and both outcomes are testable without a schema.
 *
 * <h2>Columns</h2>
 * Five are required — {@code admission_number}, {@code first_name},
 * {@code last_name}, {@code date_of_birth}, {@code gender}. The rest are optional,
 * including the class placement and all three parent blocks.
 *
 * <h2>A54 — a parent name without an email is rejected at the wrong level</h2>
 * The source checks this against the <b>header row</b>: if the file has a
 * {@code father_name} column but no {@code father_email} column, the entire import
 * is refused before a single row is read. But a file carrying both columns with
 * {@code father_name} filled and {@code father_email} blank on a given row passes
 * that check and then silently creates no parent account for that student.
 *
 * <p>Checked per row here, so the student still imports and the row is reported
 * with a specific reason rather than the whole file failing or the parent
 * vanishing.
 */
public record StudentImportRow(
        String admissionNumber,
        String firstName,
        String lastName,
        LocalDate dateOfBirth,
        String gender,
        LocalDate admissionDate,
        String bloodGroup,
        String address,
        String phone,
        String className,
        String classSection,
        Integer rollNumber,
        ParentBlock father,
        ParentBlock mother,
        ParentBlock guardian
) {

    /** The columns the template emits, in order. */
    public static final List<String> TEMPLATE_HEADERS = List.of(
            "admission_number", "first_name", "last_name", "date_of_birth", "gender",
            "admission_date", "blood_group", "address", "phone",
            "class_name", "class_section", "roll_number",
            "father_name", "father_email", "father_phone", "father_occupation", "father_address",
            "mother_name", "mother_email", "mother_phone", "mother_occupation", "mother_address",
            "guardian_name", "guardian_email", "guardian_phone", "guardian_occupation",
            "guardian_address");

    /** Columns a file must carry, whatever else it omits. */
    public static final List<String> REQUIRED_HEADERS = List.of(
            "admission_number", "first_name", "last_name", "date_of_birth", "gender");

    /** One parent or guardian. Null when the row names none. */
    public record ParentBlock(
            String relationship,
            String name,
            String email,
            String phone,
            String occupation,
            String address
    ) {
        public boolean isPresent() {
            return name != null && !name.isBlank();
        }
    }

    /** A parsed row, or the reasons it could not be. */
    public record ParseResult(StudentImportRow row, List<String> errors) {

        public boolean isValid() {
            return errors.isEmpty();
        }

        static ParseResult invalid(List<String> errors) {
            return new ParseResult(null, List.copyOf(errors));
        }

        static ParseResult valid(StudentImportRow row) {
            return new ParseResult(row, List.of());
        }
    }

    /**
     * Parses and validates one row.
     *
     * <p>Collects <b>every</b> problem rather than stopping at the first, so a
     * person fixing a spreadsheet sees all of them in one pass.
     *
     * @param values column name to cell value, already trimmed of the header row
     */
    public static ParseResult parse(Map<String, String> values) {
        List<String> errors = new ArrayList<>();

        String admissionNumber = required(values, "admission_number", errors);
        String firstName = required(values, "first_name", errors);
        String lastName = required(values, "last_name", errors);

        LocalDate dateOfBirth = date(values, "date_of_birth", errors, true);
        LocalDate admissionDate = date(values, "admission_date", errors, false);

        String gender = normalisedGender(value(values, "gender"), errors);

        Integer rollNumber = null;
        String rawRoll = value(values, "roll_number");
        if (rawRoll != null && !rawRoll.isBlank()) {
            try {
                rollNumber = Integer.valueOf(rawRoll.trim());
                if (rollNumber <= 0) {
                    errors.add("roll_number must be a positive number");
                }
            } catch (NumberFormatException e) {
                errors.add("roll_number must be a number");
            }
        }

        // A class section without a class name places nobody, and silently
        // ignoring it would leave the student unenrolled with no explanation.
        String className = value(values, "class_name");
        String classSection = value(values, "class_section");
        if (blank(className) && !blank(classSection)) {
            errors.add("class_section was given without class_name");
        }

        ParentBlock father = parentBlock(values, "father", errors);
        ParentBlock mother = parentBlock(values, "mother", errors);
        ParentBlock guardian = parentBlock(values, "guardian", errors);

        if (!errors.isEmpty()) {
            return ParseResult.invalid(errors);
        }

        return ParseResult.valid(new StudentImportRow(
                admissionNumber, firstName, lastName, dateOfBirth, gender,
                admissionDate, value(values, "blood_group"), value(values, "address"),
                value(values, "phone"), className, classSection, rollNumber,
                father, mother, guardian));
    }

    /**
     * Reads one parent block.
     *
     * <p>A name without an email is an error on that row (A54): the source only
     * checks this at header level, so such a row imports the student and silently
     * creates no parent.
     */
    private static ParentBlock parentBlock(Map<String, String> values, String prefix,
                                           List<String> errors) {
        String name = value(values, prefix + "_name");
        String email = value(values, prefix + "_email");

        if (blank(name)) {
            // An email with no name is ignored rather than rejected — there is
            // nobody to create an account for.
            return null;
        }

        if (blank(email)) {
            errors.add(prefix + "_name was given without " + prefix + "_email; "
                    + "an email is required to create the parent account");
            return null;
        }

        if (!email.contains("@") || email.startsWith("@") || email.endsWith("@")) {
            errors.add(prefix + "_email is not a valid email address");
            return null;
        }

        return new ParentBlock(prefix, name, email.trim().toLowerCase(Locale.ROOT),
                value(values, prefix + "_phone"),
                value(values, prefix + "_occupation"),
                value(values, prefix + "_address"));
    }

    /** Every parent block present on this row, in father/mother/guardian order. */
    public List<ParentBlock> parents() {
        List<ParentBlock> present = new ArrayList<>(3);
        if (father != null) {
            present.add(father);
        }
        if (mother != null) {
            present.add(mother);
        }
        if (guardian != null) {
            present.add(guardian);
        }
        return present;
    }

    /** Whether the row asks for a class placement. */
    public boolean hasClassPlacement() {
        return !blank(className);
    }

    // --- parsing helpers -----------------------------------------------------

    private static String value(Map<String, String> values, String key) {
        String raw = values.get(key);
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String required(Map<String, String> values, String key, List<String> errors) {
        String found = value(values, key);
        if (found == null) {
            errors.add(key + " is required");
        }
        return found;
    }

    /**
     * Parses a date in {@code yyyy-MM-dd}.
     *
     * <p>One format only. Accepting several would mean guessing whether
     * {@code 03/04/2015} is March or April, and getting a child's date of birth
     * wrong is worse than refusing the row.
     */
    private static LocalDate date(Map<String, String> values, String key,
                                  List<String> errors, boolean mandatory) {
        String raw = value(values, key);

        if (raw == null) {
            if (mandatory) {
                errors.add(key + " is required");
            }
            return null;
        }

        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException e) {
            errors.add(key + " must be a date in YYYY-MM-DD format");
            return null;
        }
    }

    /**
     * Normalises gender to the stored form.
     *
     * <p>Accepts common spellings and casings, since the file is typed by hand.
     */
    private static String normalisedGender(String raw, List<String> errors) {
        if (raw == null) {
            errors.add("gender is required");
            return null;
        }

        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "m", "male" -> "male";
            case "f", "female" -> "female";
            case "o", "other" -> "other";
            default -> {
                errors.add("gender must be one of: male, female, other");
                yield null;
            }
        };
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** The row as a map, for the {@code row_data} JSON on an error record. */
    public static Map<String, String> asRowData(Map<String, String> values) {
        return new LinkedHashMap<>(values);
    }
}

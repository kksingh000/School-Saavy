package com.schoolsaavy.platform.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.platform.domain.ActivityLog;

/**
 * Builds {@link ActivityLog} instances.
 *
 * <p>Separate from {@link ActivityLogger} so the entity can keep a protected
 * no-arg constructor for JPA while still being assembled in one place, and so the
 * construction is unit-testable without a repository.
 */
final class ActivityLogFactory {

    /** Column widths from the schema; longer values are truncated rather than rejected. */
    private static final int DESCRIPTION_MAX = 255;
    private static final int MODULE_MAX = 255;
    private static final int ACTION_MAX = 255;

    private ActivityLogFactory() {
    }

    static ActivityLog create(ActivityLogger.Snapshot snapshot,
                              String action,
                              String module,
                              String description,
                              String subjectType,
                              Long subjectId,
                              JsonNode properties,
                              ActivityLog.Severity severity,
                              Integer responseTimeMs) {
        ActivityLog entry = new ActivityLog();

        entry.setSchoolId(snapshot.schoolId());
        entry.setUserId(snapshot.userId());
        entry.setUserType(snapshot.userType());
        entry.setUserName(snapshot.userName());
        entry.setIpAddress(snapshot.ipAddress());
        entry.setUserAgent(snapshot.userAgent());

        // These three are NOT NULL in the schema. Truncating keeps a long generated
        // description from failing the insert and losing the audit entry entirely.
        entry.setAction(truncate(action, ACTION_MAX));
        entry.setModule(truncate(module, MODULE_MAX));
        entry.setDescription(truncate(description, DESCRIPTION_MAX));

        entry.setSubjectType(subjectType);
        entry.setSubjectId(subjectId);
        entry.setProperties(properties);
        entry.setSeverity(severity != null ? severity : ActivityLog.Severity.INFO);
        entry.setResponseTimeMs(responseTimeMs);

        return entry;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}

package com.schoolsaavy.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Sender identity and the operations mailbox, mirroring Laravel's
 * {@code MAIL_FROM_*} and {@code ADMIN_EMAIL} variables.
 *
 * <p>Kept separate from Spring's own {@code spring.mail.*} (host, port,
 * credentials), which configures transport rather than message content.
 *
 * @param adminAddress recipient for scheduled-task failure output; the source
 *                     passes it to {@code emailOutputOnFailure(env('ADMIN_EMAIL'))}
 *                     on all seven scheduled commands. May be blank.
 * @param contactRecipients who receives a new contact-form enquiry.
 *                     <b>A62:</b> the source hard-codes two addresses in
 *                     {@code ProcessContactFormSubmission} —
 *                     {@code hello@schoolsaavy.com} and a personal Gmail address.
 *                     A personal mailbox in production source is a Rule 6 violation
 *                     and a liability when that person leaves. Configured here,
 *                     comma-separated, with no default.
 */
@ConfigurationProperties(prefix = "schoolsaavy.mail")
public record AppMailProperties(
        String fromAddress,
        String fromName,
        String adminAddress,
        java.util.List<String> contactRecipients
) {
    public AppMailProperties {
        if (fromAddress == null || fromAddress.isBlank()) {
            fromAddress = "hello@example.com";
        }
        if (fromName == null || fromName.isBlank()) {
            fromName = "SchoolSaavy";
        }
        if (contactRecipients == null) {
            contactRecipients = java.util.List.of();
        }
    }

    public boolean hasAdminAddress() {
        return adminAddress != null && !adminAddress.isBlank();
    }
}

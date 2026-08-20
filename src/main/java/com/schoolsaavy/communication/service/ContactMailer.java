package com.schoolsaavy.communication.service;

import com.schoolsaavy.common.config.AppMailProperties;
import com.schoolsaavy.common.mail.MailService;
import com.schoolsaavy.communication.domain.ContactSubmission;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The two emails a contact-form submission produces.
 *
 * <p>Ports {@code ProcessContactFormSubmission}, which sends
 * {@code ContactFormSubmission} to the operations mailbox and
 * {@code ContactFormAutoReply} to the person who filled in the form.
 *
 * <h2>A62 — the source hard-codes its recipients</h2>
 * <pre>{@code
 * Mail::to('hello@schoolsaavy.com')->send(new ContactFormSubmission(…));
 * Mail::to('a-developer-personal-gmail@example.com')->send(new ContactFormSubmission(…));
 * }</pre>
 *
 * <p>Two addresses baked into production source, one of them a <b>personal Gmail
 * account</b>. That is a Rule 6 violation and a liability the day that person
 * leaves — enquiries keep arriving in a mailbox nobody at the company controls,
 * and changing it needs a code deploy.
 *
 * <p>Recipients now come from {@code schoolsaavy.mail.contact-recipients}, with
 * <b>no default</b>: an unconfigured deployment logs a warning rather than silently
 * mailing an address the operator did not choose.
 *
 * <h2>Failure is not the submitter's problem</h2>
 * Both sends are {@code @Async} and swallow their failures. The submission is
 * already stored; a mail-server outage must not turn a successful enquiry into an
 * error page for someone evaluating the product.
 */
@Service
public class ContactMailer {

    private static final Logger log = LoggerFactory.getLogger(ContactMailer.class);

    private static final String OPS_SUBJECT = "New Contact Form Submission - SchoolSaavy";
    private static final String REPLY_SUBJECT = "Thank you for your interest in SchoolSaavy";

    private final MailService mail;
    private final AppMailProperties properties;

    public ContactMailer(MailService mail, AppMailProperties properties) {
        this.mail = mail;
        this.properties = properties;
    }

    /**
     * Sends both emails for one submission.
     *
     * <p>Called after the submission has been committed, so neither send can roll
     * one back.
     */
    @Async
    public void onSubmission(ContactSubmission submission) {
        notifyOperations(submission);
        acknowledgeSubmitter(submission);
    }

    /** The internal enquiry notification. */
    private void notifyOperations(ContactSubmission submission) {
        var recipients = properties.contactRecipients();

        if (recipients.isEmpty()) {
            // Deliberately loud: a school evaluating the product has just filled in
            // the form and nobody is going to see it.
            log.warn("Contact submission {} received but schoolsaavy.mail.contact-recipients "
                    + "is not configured — nobody was notified", submission.getId());
            return;
        }

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("submissionId", submission.getId());
        model.put("fullName", submission.getFullName());
        model.put("email", submission.getEmail());
        model.put("schoolName", submission.getSchoolName());
        model.put("userRole", submission.getUserRole() == null
                ? null : submission.getUserRole().getValue());
        model.put("totalStudents", submission.getTotalStudents());
        model.put("message", submission.getMessage());

        // The advisory bot score, surfaced so a human triaging can see it — it
        // gates nothing (A31).
        Map<String, Object> score = submission.getSpamScore();
        model.put("riskLevel", score == null ? null : score.get("risk_level"));
        model.put("riskScore", score == null ? null : score.get("total_score"));

        for (String recipient : recipients) {
            send(recipient, OPS_SUBJECT, "contact-form-submission", model,
                    "operations notification");
        }
    }

    /** The acknowledgement to whoever submitted the form. */
    private void acknowledgeSubmitter(ContactSubmission submission) {
        Map<String, Object> model = new LinkedHashMap<>();
        model.put("fullName", submission.getFullName());
        model.put("schoolName", submission.getSchoolName());
        model.put("message", submission.getMessage());

        send(submission.getEmail(), REPLY_SUBJECT, "contact-form-auto-reply", model,
                "auto-reply");
    }

    /**
     * Sends one email, logging and swallowing failure.
     *
     * <p>The submission is already stored. A mail failure is an operational problem
     * to investigate in the log, not something to surface to the submitter.
     */
    private void send(String to, String subject, String template,
                      Map<String, Object> model, String what) {
        try {
            mail.sendHtml(to, subject, template, model);
            log.info("Sent contact {} to {}", what, to);

        } catch (RuntimeException e) {
            log.error("Failed to send contact {} to {}: {}", what, to, e.getMessage());
        }
    }
}

package com.schoolsaavy.common.mail;

import com.schoolsaavy.common.config.AppMailProperties;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.io.UnsupportedEncodingException;
import java.util.Map;

/**
 * Renders and sends the application's transactional email.
 *
 * <p>Replaces Laravel's {@code Mailable} + Blade pairing: the {@code Mailable}
 * class becomes a call to {@link #sendHtml}, and the Blade view becomes a
 * Thymeleaf template under {@code templates/mail/}.
 *
 * <p>Sending is synchronous here, matching the source — {@code PasswordResetService}
 * calls {@code Mail::to($email)->send(...)} inline rather than queueing it, so a
 * slow SMTP server delays the HTTP response in both implementations. Moving it to
 * the job queue would be an improvement but would change the endpoint's failure
 * mode (a bad SMTP config currently surfaces as a 500 to the caller), so it is
 * left alone.
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;
    private final AppMailProperties properties;

    public MailService(JavaMailSender mailSender,
                       TemplateEngine templateEngine,
                       AppMailProperties properties) {
        this.mailSender = mailSender;
        this.templateEngine = templateEngine;
        this.properties = properties;
    }

    /**
     * Renders {@code templates/mail/{template}.html} and sends it as an HTML email.
     *
     * @param template template name without the {@code mail/} prefix or extension
     * @param model    variables the template binds to
     * @throws IllegalStateException if the message cannot be built or sent; callers
     *                               decide whether that is fatal
     */
    public void sendHtml(String to, String subject, String template, Map<String, Object> model) {
        try {
            Context context = new Context();
            context.setVariables(model);
            String body = templateEngine.process("mail/" + template, context);

            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(properties.fromAddress(), properties.fromName());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body, true);

            mailSender.send(message);
            log.debug("Sent '{}' to {}", subject, to);
        } catch (jakarta.mail.MessagingException | UnsupportedEncodingException e) {
            throw new IllegalStateException("Failed to build email: " + subject, e);
        }
    }
}

package com.shelflife.notify;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Sends email through an SMTP server, such as Gmail with an app password. Active when
 * {@code shelflife.mail.provider} is {@code smtp}. Failures surface as exceptions so the digest
 * job can try again later.
 */
@Component
@ConditionalOnProperty(name = "shelflife.mail.provider", havingValue = "smtp")
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mail;
    private final String from;

    public SmtpEmailSender(JavaMailSender mail, @Value("${shelflife.mail.from:}") String from,
            @Value("${spring.mail.username:}") String username) {
        if (from == null || from.isBlank()) {
            from = username;
        }
        if (from == null || from.isBlank()) {
            throw new IllegalStateException("Set MAIL_FROM or SMTP_USERNAME to send email with MAIL_PROVIDER=smtp");
        }
        this.mail = mail;
        this.from = from.trim();
    }

    @Override
    public void send(EmailMessage message) {
        SimpleMailMessage email = new SimpleMailMessage();
        email.setFrom(from);
        email.setTo(message.to());
        email.setSubject(message.subject());
        email.setText(message.body());
        mail.send(email);
    }
}

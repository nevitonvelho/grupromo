package com.grupix.shared.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Envio de e-mails transacionais via SMTP (Mailpit em desenvolvimento; SES/Resend/Brevo etc. em produção).
 * Falhas de envio são registradas e não interrompem o fluxo do usuário.
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private final JavaMailSender sender;
    private final String from;

    public MailService(JavaMailSender sender, @Value("${grupix.mail.from:Grupromo <nao-responda@grupix.local>}") String from) {
        this.sender = sender;
        this.from = from;
    }

    public void send(String to, String subject, String body) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        try {
            sender.send(message);
        } catch (MailException ex) {
            // Não registra destinatário nem conteúdo (pode conter link de redefinição).
            log.error("Falha ao enviar e-mail '{}': {}", subject, ex.getClass().getSimpleName());
        }
    }
}

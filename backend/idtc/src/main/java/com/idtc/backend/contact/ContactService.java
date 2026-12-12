package com.idtc.backend.contact;

import com.idtc.backend.auth.service.AuthService;
import com.idtc.backend.shared.api.ApiException;
import jakarta.mail.MessagingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ContactService {

    private static final Logger log = LoggerFactory.getLogger(ContactService.class);
    private static final int MAX_ATTACHMENTS = 5;
    private static final long MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024;

    private final AuthService authService;
    private final ObjectProvider<JavaMailSender> mailSenders;
    private final String host;
    private final String recipient;
    private final String from;

    public ContactService(
        AuthService authService,
        ObjectProvider<JavaMailSender> mailSenders,
        @Value("${spring.mail.host:}") String host,
        @Value("${app.contact.recipient:}") String recipient,
        @Value("${app.contact.from:}") String from
    ) {
        this.authService = authService;
        this.mailSenders = mailSenders;
        this.host = host;
        this.recipient = recipient;
        this.from = from;
    }

    public void send(ContactRequest request) {
        var user = authService.getAuthenticatedUser();
        List<MultipartFile> attachments = request.attachments();
        if (attachments == null) {
            attachments = List.of();
        }
        validateAttachments(attachments);

        var sender = mailSenders.getIfAvailable();
        if (sender == null || host.isBlank() || recipient.isBlank() || from.isBlank()) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "CONTACT_UNAVAILABLE",
                "El envío de contactos no está configurado."
            );
        }

        try {
            var message = sender.createMimeMessage();
            var helper = new MimeMessageHelper(
                message,
                !attachments.isEmpty(),
                StandardCharsets.UTF_8.name()
            );
            helper.setValidateAddresses(true);
            helper.setFrom(from);
            helper.setTo(recipient);
            helper.setReplyTo(user.email());
            helper.setSubject(request.subject().strip());
            helper.setText(
                "Contacto desde iDTC\nUsuario: " +
                    user.firstName() +
                    " " +
                    user.lastName() +
                    "\nCorreo: " +
                    user.email() +
                    "\n\n" +
                    request.body().strip(),
                false
            );
            for (var attachment : attachments) {
                helper.addAttachment(
                    filename(attachment),
                    attachment::getInputStream,
                    "application/octet-stream"
                );
            }
            sender.send(message);
        } catch (MessagingException | MailException exception) {
            log.warn("Falló el envío de contacto: {}", exception.getClass().getSimpleName());
            throw new ApiException(
                HttpStatus.BAD_GATEWAY,
                "CONTACT_SEND_FAILED",
                "No se pudo enviar el mensaje de contacto."
            );
        }
    }

    private void validateAttachments(List<MultipartFile> attachments) {
        if (attachments.size() > MAX_ATTACHMENTS) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "CONTACT_TOO_MANY_ATTACHMENTS",
                "Se permiten hasta 5 archivos adjuntos."
            );
        }
        long total = 0;
        for (var attachment : attachments) {
            if (
                attachment.isEmpty() || filename(attachment).isBlank() || filename(attachment).length() > 255
            ) {
                throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "CONTACT_INVALID_ATTACHMENT",
                    "Uno de los archivos adjuntos no es válido o está vacío."
                );
            }
            total += attachment.getSize();
            if (total > MAX_ATTACHMENT_BYTES) {
                throw new ApiException(
                    HttpStatus.CONTENT_TOO_LARGE,
                    "CONTACT_ATTACHMENTS_TOO_LARGE",
                    "Los archivos adjuntos no pueden superar 10 MiB en total."
                );
            }
        }
    }

    private String filename(MultipartFile attachment) {
        String name = attachment.getOriginalFilename();
        if (name == null) {
            return "";
        }
        name = name.replace('\\', '/');
        return name
            .substring(name.lastIndexOf('/') + 1)
            .replaceAll("[\\p{Cntrl}]", "")
            .strip();
    }
}

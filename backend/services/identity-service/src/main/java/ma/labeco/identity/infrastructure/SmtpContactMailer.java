package ma.labeco.identity.infrastructure;

import ma.labeco.identity.api.dto.ContactDtos.ContactMessage;
import ma.labeco.identity.application.ContactMailer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Transmet le message au service client. « Repondre » dans la messagerie du
 * service client ecrit directement a l'expediteur (Reply-To) ; aucun e-mail
 * n'est envoye a l'adresse saisie, pour que le formulaire ne puisse pas servir
 * a expedier des messages a un tiers.
 */
@Component
public class SmtpContactMailer implements ContactMailer {

    private final JavaMailSender mail;
    private final String from;
    private final String support;

    public SmtpContactMailer(JavaMailSender mail,
                             @Value("${labeco.mail.from}") String from,
                             @Value("${labeco.contact.to}") String support) {
        this.mail = mail;
        this.from = from;
        this.support = support;
    }

    @Override
    public void forwardToSupport(ContactMessage message, String subjectLabel) {
        SimpleMailMessage email = new SimpleMailMessage();
        email.setFrom(from);
        email.setTo(support);
        email.setReplyTo(message.email());
        email.setSubject("[%s] %s — %s".formatted(message.reference(), subjectLabel, message.name()));
        email.setText("""
                Nouveau message reçu depuis la page « Assistance & Contact ».

                Objet        : %s
                Nom          : %s
                E-mail       : %s
                Téléphone    : %s
                Établissement: %s
                Commande     : %s

                %s

                — Répondez directement à ce message pour écrire à l'expéditeur.
                  Marquez-le comme traité dans la console : Administration › Messages.
                """.formatted(subjectLabel, message.name(), message.email(), orDash(message.phone()),
                orDash(message.company()), orDash(message.orderReference()), message.message()));
        mail.send(email);
    }

    private static String orDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }
}

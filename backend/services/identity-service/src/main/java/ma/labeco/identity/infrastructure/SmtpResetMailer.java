package ma.labeco.identity.infrastructure;

import java.time.Duration;
import ma.labeco.identity.application.ResetMailer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Envoi par SMTP. En developpement, le serveur est Mailpit (docker-compose) :
 * il capture tout et l'affiche sur http://localhost:8025, rien ne part.
 */
@Component
public class SmtpResetMailer implements ResetMailer {

    private final JavaMailSender mail;
    private final String from;

    public SmtpResetMailer(JavaMailSender mail, @Value("${labeco.mail.from}") String from) {
        this.mail = mail;
        this.from = from;
    }

    @Override
    public void sendResetLink(String email, String firstName, String link, Duration validity) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("Réinitialisation de votre mot de passe LabEco");
        message.setText("""
                Bonjour %s,

                Vous avez demandé à réinitialiser le mot de passe de votre espace LabEco.
                Choisissez-en un nouveau en ouvrant ce lien, valable %d minutes et utilisable une seule fois :

                %s

                Si vous n'êtes pas à l'origine de cette demande, ignorez ce message :
                votre mot de passe actuel reste valable.

                — LabEco Maroc
                """.formatted(firstName, validity.toMinutes(), link));
        mail.send(message);
    }
}

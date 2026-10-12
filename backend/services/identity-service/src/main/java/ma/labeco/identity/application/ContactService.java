package ma.labeco.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Year;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.api.dto.ContactDtos.ContactMessage;
import ma.labeco.identity.api.dto.ContactDtos.ContactReceipt;
import ma.labeco.identity.api.dto.ContactDtos.ContactRequest;
import ma.labeco.identity.infrastructure.ContactRepository;
import ma.labeco.identity.infrastructure.ContactRepository.NewMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * Messages de la page « Assistance & Contact » : enregistres, puis transmis
 * au service client par e-mail.
 */
@Service
public class ContactService {

    private static final Logger log = LoggerFactory.getLogger(ContactService.class);

    /** Libelles des objets, identiques a ceux du formulaire. */
    static final Map<String, String> SUBJECTS = Map.of(
            "commercial", "Question commerciale ou cotation",
            "commande", "Suivi de commande ou de livraison",
            "sav", "SAV, étalonnage et qualification",
            "catalogue", "Demande de catalogue",
            "compte", "Compte client et facturation",
            "autre", "Autre demande");

    /** Au plus 3 messages par adresse et par quart d'heure : assez pour un humain, pas pour un robot. */
    static final int MAX_PER_WINDOW = 3;
    static final Duration WINDOW = Duration.ofMinutes(15);

    private final ContactRepository messages;
    private final ContactMailer mailer;
    private final Executor background;
    private final Clock clock;

    public ContactService(ContactRepository messages, ContactMailer mailer,
                          @Qualifier("applicationTaskExecutor") Executor background, Clock clock) {
        this.messages = messages;
        this.mailer = mailer;
        this.background = background;
        this.clock = clock;
    }

    public ContactReceipt submit(ContactRequest request) {
        if (request.website() != null && !request.website().isBlank()) {
            // Robot : meme reponse qu'un envoi reussi, pour ne rien lui apprendre.
            log.info("Message de contact ignore (champ piege rempli)");
            return new ContactReceipt("MSG-%d-00000".formatted(Year.now(clock).getValue()));
        }
        String email = request.email().trim();
        if (messages.countSince(email, clock.instant().minus(WINDOW)) >= MAX_PER_WINDOW) {
            throw new BusinessException("TOO_MANY_MESSAGES",
                    "Vous avez déjà envoyé plusieurs messages : nous y répondons, merci de patienter quelques minutes.");
        }
        long id = messages.insert(new NewMessage(
                request.subject(),
                request.name().trim(),
                email,
                blankToNull(request.phone()),
                blankToNull(request.company()),
                blankToNull(request.orderReference()),
                request.message().trim()));
        ContactMessage saved = messages.findById(id).orElseThrow();

        // En tache de fond : la reponse n'attend pas le serveur SMTP, et une
        // panne d'envoi ne perd pas le message, deja enregistre.
        background.execute(() -> {
            try {
                mailer.forwardToSupport(saved, SUBJECTS.get(saved.subject()));
            } catch (RuntimeException e) {
                log.error("Message {} enregistre mais non transmis par e-mail : {}", saved.reference(), e.getMessage());
            }
        });
        return new ContactReceipt(saved.reference());
    }

    public List<ContactMessage> latest() {
        return messages.latest(200);
    }

    public ContactMessage markHandled(long id, String note) {
        if (!messages.markHandled(id, blankToNull(note))) {
            throw new BusinessException("MESSAGE_NOT_FOUND", "Message introuvable : " + id);
        }
        return messages.findById(id).orElseThrow();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

package ma.labeco.identity.application;

import java.time.Duration;

/** Envoi du lien de reinitialisation. Interface : les tests n'envoient rien. */
public interface ResetMailer {

    void sendResetLink(String email, String firstName, String link, Duration validity);
}

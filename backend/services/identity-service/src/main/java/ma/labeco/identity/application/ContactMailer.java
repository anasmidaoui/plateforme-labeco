package ma.labeco.identity.application;

import ma.labeco.identity.api.dto.ContactDtos.ContactMessage;

/** Transmission d'un message de contact au service client. Interface : les tests n'envoient rien. */
public interface ContactMailer {

    void forwardToSupport(ContactMessage message, String subjectLabel);
}

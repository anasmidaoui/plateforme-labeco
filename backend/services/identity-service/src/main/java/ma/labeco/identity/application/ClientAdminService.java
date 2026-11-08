package ma.labeco.identity.application;

import java.util.List;
import java.util.UUID;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.api.dto.ClientDtos.ClientDeletion;
import ma.labeco.identity.api.dto.ClientDtos.ClientView;
import ma.labeco.identity.infrastructure.AccountRepository;
import ma.labeco.identity.infrastructure.ClientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gestion des comptes clients par la console : desactiver (reversible) ou
 * supprimer (definitif). Les commandes et factures, dans d'autres services,
 * ne sont pas touchees.
 */
@Service
public class ClientAdminService {

    private static final Logger log = LoggerFactory.getLogger(ClientAdminService.class);

    private final ClientRepository clients;
    private final AccountRepository accounts;

    public ClientAdminService(ClientRepository clients, AccountRepository accounts) {
        this.clients = clients;
        this.accounts = accounts;
    }

    public List<ClientView> list() {
        return clients.all();
    }

    /**
     * Un compte desactive ne peut plus se connecter (AuthService.login) ; ses
     * liens « mot de passe oublie » en cours ne servent plus.
     */
    @Transactional
    public ClientView setActive(UUID id, boolean active) {
        long userId = clients.setActive(id, active).orElseThrow(() -> notFound());
        if (!active) {
            accounts.consumeResetTokens(userId);
        }
        log.info("Compte client {} {} depuis la console", id, active ? "reactive" : "desactive");
        return clients.find(id).orElseThrow(() -> notFound());
    }

    /** Supprime le compte, puis son laboratoire s'il n'en a plus aucun. */
    @Transactional
    public ClientDeletion delete(UUID id) {
        ClientView client = clients.find(id).orElseThrow(() -> notFound());
        long organizationId = clients.delete(id).orElseThrow(() -> notFound());
        boolean organizationDeleted = clients.deleteOrganizationIfEmpty(organizationId);
        log.info("Compte client {} supprime depuis la console{}", id,
                organizationDeleted ? ", avec son laboratoire" : "");
        return new ClientDeletion(client.email(), client.company(), organizationDeleted);
    }

    private static BusinessException notFound() {
        return new BusinessException("CLIENT_NOT_FOUND", "Compte client introuvable : il a peut-être déjà été supprimé.");
    }
}

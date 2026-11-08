package ma.labeco.identity.application;

import java.util.Optional;
import java.util.UUID;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.infrastructure.AccountRepository;
import ma.labeco.identity.infrastructure.AccountRepository.Account;
import org.springframework.stereotype.Component;

/**
 * Compte client derriere un jeton, relu en base a chaque appel : un compte
 * supprime ou desactive depuis la console est refuse aussitot, et le
 * laboratoire n'est jamais pris dans la requete.
 */
@Component
public class CurrentClient {

    /** Ids internes : ils ne sortent pas du service. */
    public record Client(long userId, long organizationId) {
    }

    private final AccountRepository accounts;

    public CurrentClient(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public Client of(String subject) {
        Account account = parseUuid(subject)
                .flatMap(accounts::findByPublicId)
                .filter(Account::active)
                .orElseThrow(() -> new BusinessException("SESSION_EXPIRED",
                        "Votre session n'est plus valide. Reconnectez-vous."));
        if (account.organizationId() == null) {
            throw new BusinessException("CLIENT_ONLY", "Réservé aux comptes clients.");
        }
        return new Client(account.id(), account.organizationId());
    }

    private static Optional<UUID> parseUuid(String subject) {
        try {
            return Optional.of(UUID.fromString(subject));
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
    }
}

package ma.labeco.identity.config;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import ma.labeco.common.security.DeploymentGuard;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * En production (LABECO_ENVIRONMENT=production), refuse de demarrer tant que
 * les e-mails partent vers Mailpit ou que les liens envoyes pointent sur
 * localhost : le « mot de passe oublie » semblerait marcher, mais personne ne
 * recevrait rien, ou recevrait un lien inutilisable.
 */
@Component
public class ProductionReadiness {

    /** Serveurs SMTP de developpement : Mailpit en conteneur ou en local. */
    private static final Set<String> DEV_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]", "0.0.0.0", "mailpit");

    public ProductionReadiness(Environment environment,
                               @Value("${spring.mail.host}") String mailHost,
                               @Value("${labeco.front-url}") String frontUrl) {
        DeploymentGuard.requireInProduction(environment, isDevMailHost(mailHost),
                "MAIL_HOST vaut « " + mailHost + " » : les e-mails n'arriveraient a personne. "
                        + "Indiquez le serveur SMTP reel (MAIL_HOST, MAIL_PORT, SPRING_MAIL_USERNAME, SPRING_MAIL_PASSWORD).");
        DeploymentGuard.requireInProduction(environment, !isPublicUrl(frontUrl),
                "FRONT_URL vaut « " + frontUrl + " » : les liens envoyes par e-mail seraient inutilisables. "
                        + "Indiquez l'adresse publique du site, en https.");
    }

    static boolean isDevMailHost(String host) {
        return host == null || host.isBlank() || DEV_HOSTS.contains(host.trim().toLowerCase(Locale.ROOT));
    }

    /** Adresse joignable depuis la boite mail d'un client : https et pas une machine locale. */
    static boolean isPublicUrl(String url) {
        try {
            URI uri = URI.create(url.trim());
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && host != null
                    && !DEV_HOSTS.contains(host.toLowerCase(Locale.ROOT))
                    && !host.startsWith("127.");
        } catch (IllegalArgumentException | NullPointerException e) {
            return false;
        }
    }
}

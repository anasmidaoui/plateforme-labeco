package ma.labeco.catalog.infrastructure.http;

import java.util.Optional;
import ma.labeco.catalog.application.port.IdentityPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Lit le profil du client (/api/auth/me) avec son propre jeton. */
@Component
public class IdentityHttpAdapter implements IdentityPort {

    private static final Logger log = LoggerFactory.getLogger(IdentityHttpAdapter.class);

    private final RestClient client;

    public IdentityHttpAdapter(@Qualifier("identityClient") RestClient client) {
        this.client = client;
    }

    @Override
    public Optional<LabProfile> profile(String bearerToken) {
        try {
            return Optional.ofNullable(client.get()
                    .uri("/api/auth/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                    .retrieve()
                    .body(LabProfile.class));
        } catch (RuntimeException e) {
            log.warn("identity-service injoignable, avis signe sans type ni ville ({})", e.getMessage());
            return Optional.empty();
        }
    }
}

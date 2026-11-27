package ma.labeco.common.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Réglages du client de jetons d'un service appelant (catalog-service,
 * order-service) : ses jetons de service sont demandés à identity-service
 * (POST /oauth2/token) avant d'appeler un autre service.
 *
 * @param clientId       identité du service auprès d'identity-service ; vide :
 *                       spring.application.name
 * @param clientSecret   son secret, fourni par l'environnement (ex. ORDER_SERVICE_SECRET) ;
 *                       vide : secret de développement, refusé hors développement et test
 * @param renewBefore    renouvellement avant l'expiration d'un jeton
 * @param connectTimeout délai de connexion à identity-service
 * @param readTimeout    délai de réponse d'identity-service
 */
@ConfigurationProperties("labeco.service-tokens")
public record ServiceTokenSettings(String clientId, String clientSecret, Duration renewBefore,
                                   Duration connectTimeout, Duration readTimeout) {

    private static final Logger log = LoggerFactory.getLogger(ServiceTokenSettings.class);

    public ServiceTokenSettings {
        clientId = clientId == null || clientId.isBlank() ? null : clientId.trim();
        renewBefore = renewBefore == null ? ServiceTokenClient.DEFAULT_RENEW_BEFORE : renewBefore;
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(2) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(4) : readTimeout;
    }

    /**
     * Client de jetons de ce service, avec son propre RestClient vers
     * identity-service : sans intercepteur, il ne porte que l'authentification
     * HTTP Basic du service, jamais un jeton.
     *
     * @param builder     RestClient.Builder de Spring Boot (un nouveau par injection)
     * @param identityUrl adresse interne d'identity-service
     * @throws IllegalStateException hors développement et test, sans vrai secret
     */
    public ServiceTokenClient client(RestClient.Builder builder, String identityUrl, Environment environment) {
        String client = clientId != null ? clientId : environment.getProperty("spring.application.name");
        if (client == null || client.isBlank()) {
            throw new IllegalStateException("labeco.service-tokens.client-id (ou spring.application.name) est requis.");
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        RestClient identity = builder.baseUrl(identityUrl).requestFactory(factory).build();
        ServiceCredentials credentials = ServiceCredentials.resolve(client, clientSecret, secretVariable(client),
                environment, log);
        return new ServiceTokenClient(identity, credentials, Clock.systemUTC(), renewBefore);
    }

    /** Variable d'environnement du secret : ORDER_SERVICE_SECRET pour order-service. */
    static String secretVariable(String clientId) {
        return clientId.toUpperCase(Locale.ROOT).replace('-', '_') + "_SECRET";
    }

    /** Le secret n'apparaît jamais, même si la configuration est journalisée. */
    @Override
    public String toString() {
        return "ServiceTokenSettings[clientId=" + clientId + ", clientSecret=******, renewBefore=" + renewBefore
                + ", connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + "]";
    }
}

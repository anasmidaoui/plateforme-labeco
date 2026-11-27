package ma.labeco.catalog.config;

import ma.labeco.common.security.ServicePermission;
import ma.labeco.common.security.ServiceTokenClient;
import ma.labeco.common.security.ServiceTokenSettings;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Clients HTTP vers les services voisins.
 *
 * <p>Delais courts et assumes : mieux vaut un catalogue sans prix en deux
 * secondes qu'une page qui attend trente secondes un service en panne. Les
 * adaptateurs degradent alors silencieusement.
 *
 * <p>Jetons de service : seuls les clients de pricing-service et
 * d'inventory-service presentent le jeton RS256 du catalogue, ajoute par un
 * intercepteur ; les adaptateurs n'en savent rien. Les clients d'order-service
 * et d'identity-service relaient le jeton de l'utilisateur, celui de Gemini sa
 * cle d'API : aucun jeton de service n'y part.
 *
 * <p>Pas de regle CORS : le navigateur passe par nginx (ou le proxy de
 * ng serve) et ne voit qu'une origine. Une regle limitee a localhost:4200
 * refusait en 403 les ecritures de la console, sur le port 8090, que
 * nginx transmet sans son port.
 */
@Configuration
@EnableConfigurationProperties(ServiceTokenSettings.class)
public class HttpClientsConfig {

    private static SimpleClientHttpRequestFactory shortTimeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);
        return factory;
    }

    /**
     * Jetons de service du catalogue, demandés à identity-service avec son
     * secret (HTTP Basic). Client HTTP à part, sans intercepteur.
     */
    @Bean
    ServiceTokenClient serviceTokens(RestClient.Builder builder,
                                     @Value("${labeco.services.identity-url}") String identityUrl,
                                     ServiceTokenSettings settings, Environment environment) {
        return settings.client(builder, identityUrl, environment);
    }

    /** Jeton de service : sub catalog-service, aud pricing-service, scope pricing:read. */
    @Bean
    RestClient pricingClient(RestClient.Builder builder,
                             @Value("${labeco.services.pricing-url}") String url,
                             ServiceTokenClient serviceTokens) {
        return builder.baseUrl(url).requestFactory(shortTimeouts())
                .requestInterceptor(serviceTokens.bearer(ServicePermission.PRICING_READ))
                .build();
    }

    /** Jeton de service : sub catalog-service, aud inventory-service, scope inventory:read. */
    @Bean
    RestClient inventoryClient(RestClient.Builder builder,
                               @Value("${labeco.services.inventory-url}") String url,
                               ServiceTokenClient serviceTokens) {
        return builder.baseUrl(url).requestFactory(shortTimeouts())
                .requestInterceptor(serviceTokens.bearer(ServicePermission.INVENTORY_READ))
                .build();
    }

    /** Commandes livrées du client, avant d'accepter son avis (avec SON jeton). */
    @Bean
    RestClient orderClient(RestClient.Builder builder,
                           @Value("${labeco.services.order-url}") String url) {
        return builder.baseUrl(url).requestFactory(shortTimeouts()).build();
    }

    /** Profil du client (type de laboratoire, ville), pour signer son avis. */
    @Bean
    RestClient identityClient(RestClient.Builder builder,
                              @Value("${labeco.services.identity-url}") String url) {
        return builder.baseUrl(url).requestFactory(shortTimeouts()).build();
    }

    /**
     * API Gemini de l'assistant. Délai long : le modèle peut enchaîner
     * plusieurs recherches avant de répondre (nginx attend 90 s).
     */
    @Bean
    RestClient geminiHttp(RestClient.Builder builder,
                          @Value("${labeco.assistant.base-url}") String url) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(30000);
        return builder.baseUrl(url).requestFactory(factory).build();
    }
}

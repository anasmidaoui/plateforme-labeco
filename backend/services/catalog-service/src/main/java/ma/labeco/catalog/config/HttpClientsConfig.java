package ma.labeco.catalog.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Clients HTTP vers les services voisins.
 *
 * <p>Delais courts et assumes : mieux vaut un catalogue sans prix en deux
 * secondes qu'une page qui attend trente secondes un service en panne. Les
 * adaptateurs degradent alors silencieusement.
 *
 * <p>Pas de regle CORS : le navigateur passe par nginx (ou le proxy de
 * ng serve) et ne voit qu'une origine. Une regle limitee a localhost:4200
 * refusait en 403 les ecritures de la console, sur le port 8090, que
 * nginx transmet sans son port.
 */
@Configuration
public class HttpClientsConfig {

    private static SimpleClientHttpRequestFactory shortTimeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);
        return factory;
    }

    @Bean
    RestClient pricingClient(RestClient.Builder builder,
                             @Value("${labeco.services.pricing-url}") String url) {
        return builder.baseUrl(url).requestFactory(shortTimeouts()).build();
    }

    @Bean
    RestClient inventoryClient(RestClient.Builder builder,
                               @Value("${labeco.services.inventory-url}") String url) {
        return builder.baseUrl(url).requestFactory(shortTimeouts()).build();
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

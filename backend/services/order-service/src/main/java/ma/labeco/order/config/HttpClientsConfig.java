package ma.labeco.order.config;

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
 * Clients HTTP vers catalog-service et inventory-service, delais courts.
 *
 * <p>Seul le client d'inventory-service presente un jeton de service : le
 * jeton RS256 d'order-service, delivre par identity-service et ajoute par un
 * intercepteur. order-service n'en signe aucun lui-meme. Le client de
 * catalog-service n'en porte pas (tarifs de reference, route publique).
 */
@Configuration
@EnableConfigurationProperties(ServiceTokenSettings.class)
public class HttpClientsConfig {

    @Bean
    RestClient catalogClient(RestClient.Builder builder, @Value("${labeco.services.catalog-url}") String url) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        // catalog-service appelle lui-meme pricing-service (4 s au plus) : un peu plus de marge.
        factory.setReadTimeout(6000);
        return builder.baseUrl(url).requestFactory(factory).build();
    }

    /**
     * Jetons de service d'order-service, demandes a identity-service avec son
     * secret (HTTP Basic). Client HTTP a part, sans intercepteur.
     */
    @Bean
    ServiceTokenClient serviceTokens(RestClient.Builder builder,
                                     @Value("${labeco.services.identity-url}") String identityUrl,
                                     ServiceTokenSettings settings, Environment environment) {
        return settings.client(builder, identityUrl, environment);
    }

    /** Jeton de service : sub order-service, aud inventory-service, scope inventory:reserve. */
    @Bean
    RestClient inventoryClient(RestClient.Builder builder, @Value("${labeco.services.inventory-url}") String url,
                               ServiceTokenClient serviceTokens) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);
        return builder.baseUrl(url).requestFactory(factory)
                .requestInterceptor(serviceTokens.bearer(ServicePermission.INVENTORY_RESERVE))
                .build();
    }
}

package ma.labeco.catalog.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Clients HTTP vers les services voisins, et ouverture CORS pour le front.
 *
 * <p>Delais courts et assumes : mieux vaut un catalogue sans prix en deux
 * secondes qu'une page qui attend trente secondes un service en panne. Les
 * adaptateurs degradent alors silencieusement.
 */
@Configuration
public class HttpClientsConfig implements WebMvcConfigurer {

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

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("http://localhost:4200")
                .allowedMethods("GET", "POST", "OPTIONS");
    }
}

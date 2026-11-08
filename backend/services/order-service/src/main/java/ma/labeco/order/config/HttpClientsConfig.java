package ma.labeco.order.config;

import java.time.Clock;
import ma.labeco.common.security.JwtProperties;
import ma.labeco.common.security.ServiceTokens;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Clients HTTP vers catalog-service et inventory-service, delais courts. */
@Configuration
public class HttpClientsConfig {

    @Bean
    RestClient catalogClient(RestClient.Builder builder, @Value("${labeco.services.catalog-url}") String url) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        // catalog-service appelle lui-meme pricing-service (4 s au plus) : un peu plus de marge.
        factory.setReadTimeout(6000);
        return builder.baseUrl(url).requestFactory(factory).build();
    }

    @Bean
    RestClient inventoryClient(RestClient.Builder builder, @Value("${labeco.services.inventory-url}") String url) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);
        return builder.baseUrl(url).requestFactory(factory).build();
    }

    /** Jeton presente a inventory-service, signe avec JWT_SECRET comme les sessions. */
    @Bean
    ServiceTokens serviceTokens(JwtProperties properties) {
        return new ServiceTokens(properties.key(), "order-service", Clock.systemUTC());
    }
}

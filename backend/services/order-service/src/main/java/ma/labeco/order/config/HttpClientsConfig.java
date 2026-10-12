package ma.labeco.order.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Client HTTP vers catalog-service, delais courts comme dans catalog-service lui-meme. */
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
}

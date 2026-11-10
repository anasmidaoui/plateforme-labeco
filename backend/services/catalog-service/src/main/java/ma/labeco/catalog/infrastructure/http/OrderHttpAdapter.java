package ma.labeco.catalog.infrastructure.http;

import java.util.List;
import java.util.Map;
import ma.labeco.catalog.application.port.OrderPort;
import ma.labeco.common.core.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Appelle order-service avec le jeton du client : order-service ne répond que
 * pour le laboratoire inscrit dans ce jeton, catalog-service ne peut donc pas
 * se renseigner sur un autre.
 */
@Component
public class OrderHttpAdapter implements OrderPort {

    private static final Logger log = LoggerFactory.getLogger(OrderHttpAdapter.class);
    private static final ParameterizedTypeReference<List<String>> REFS = new ParameterizedTypeReference<>() {
    };

    private final RestClient client;

    public OrderHttpAdapter(@Qualifier("orderClient") RestClient client) {
        this.client = client;
    }

    @Override
    public List<String> deliveredRefs(String bearerToken, List<String> refs) {
        if (refs == null || refs.isEmpty()) {
            return List.of();
        }
        try {
            List<String> body = client.post()
                    .uri("/api/orders/delivered-refs")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                    .body(Map.of("refs", refs))
                    .retrieve()
                    .body(REFS);
            return body == null ? List.of() : body;
        } catch (RuntimeException e) {
            log.warn("order-service injoignable pour verifier une livraison ({})", e.getMessage());
            throw new BusinessException("REVIEWS_UNAVAILABLE",
                    "Impossible de vérifier vos commandes pour le moment : réessayez dans quelques minutes.");
        }
    }
}

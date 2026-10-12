package ma.labeco.catalog.infrastructure.http;

import java.util.List;
import java.util.Map;
import ma.labeco.catalog.application.port.PricingPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Appelle pricing-service en lot.
 *
 * <p>Dégradation volontaire : si le service ne répond pas, on renvoie une carte
 * vide plutôt que de propager l'erreur. Un catalogue sans prix reste
 * consultable ; un catalogue en erreur 500 ne l'est pas.
 */
@Component
public class PricingHttpAdapter implements PricingPort {

    private static final Logger log = LoggerFactory.getLogger(PricingHttpAdapter.class);
    private static final ParameterizedTypeReference<Map<Long, Price>> TYPE =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient client;

    public PricingHttpAdapter(@Qualifier("pricingClient") RestClient client) {
        this.client = client;
    }

    @Override
    public Map<Long, Price> pricesFor(List<Long> variantIds) {
        if (variantIds == null || variantIds.isEmpty()) {
            return Map.of();
        }
        try {
            Map<Long, Price> body = client.post()
                    .uri("/api/pricing/prices")
                    .body(Map.of("variantIds", variantIds))
                    .retrieve()
                    .body(TYPE);
            return body == null ? Map.of() : body;
        } catch (RuntimeException e) {
            log.warn("pricing-service injoignable ({}), catalogue servi sans tarifs", e.getMessage());
            return Map.of();
        }
    }
}

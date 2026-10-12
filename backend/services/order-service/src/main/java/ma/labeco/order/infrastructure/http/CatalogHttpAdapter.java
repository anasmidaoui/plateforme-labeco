package ma.labeco.order.infrastructure.http;

import java.util.List;
import java.util.Map;
import ma.labeco.common.core.BusinessException;
import ma.labeco.order.application.port.CatalogPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Appelle catalog-service en lot.
 *
 * <p>A l'inverse du catalogue, qui s'affiche sans prix si pricing-service
 * tombe, une commande echoue : on n'enregistre pas une commande dont le prix
 * n'a pas pu etre verifie.
 */
@Component
public class CatalogHttpAdapter implements CatalogPort {

    private static final Logger log = LoggerFactory.getLogger(CatalogHttpAdapter.class);
    private static final ParameterizedTypeReference<List<PricedVariant>> TYPE =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient client;

    public CatalogHttpAdapter(@Qualifier("catalogClient") RestClient client) {
        this.client = client;
    }

    @Override
    public List<PricedVariant> pricedVariants(List<String> refs) {
        try {
            List<PricedVariant> body = client.post()
                    .uri("/api/catalog/variants/prices")
                    .body(Map.of("refs", refs))
                    .retrieve()
                    .body(TYPE);
            return body == null ? List.of() : body;
        } catch (RuntimeException e) {
            log.warn("catalog-service injoignable ({}), commande refusee", e.getMessage());
            throw new BusinessException("CATALOG_UNAVAILABLE",
                    "Les tarifs n'ont pas pu être vérifiés : la commande n'a pas été enregistrée. "
                            + "Réessayez dans un instant.");
        }
    }
}

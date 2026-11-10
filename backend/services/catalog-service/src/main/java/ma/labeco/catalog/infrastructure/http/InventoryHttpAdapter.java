package ma.labeco.catalog.infrastructure.http;

import java.util.List;
import java.util.Map;
import ma.labeco.catalog.application.port.InventoryPort;
import ma.labeco.catalog.application.port.InventoryPort.Depot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Appelle inventory-service en lot, avec la meme degradation que les tarifs.
 */
@Component
public class InventoryHttpAdapter implements InventoryPort {

    private static final Logger log = LoggerFactory.getLogger(InventoryHttpAdapter.class);
    private static final ParameterizedTypeReference<Map<Long, Availability>> TYPE =
            new ParameterizedTypeReference<>() {
            };

    private static final ParameterizedTypeReference<Map<Long, List<Depot>>> DEPOTS =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient client;

    public InventoryHttpAdapter(@Qualifier("inventoryClient") RestClient client) {
        this.client = client;
    }

    @Override
    public Map<Long, Availability> availabilityFor(List<Long> variantIds) {
        if (variantIds == null || variantIds.isEmpty()) {
            return Map.of();
        }
        try {
            Map<Long, Availability> body = client.post()
                    .uri("/api/inventory/availability")
                    .body(Map.of("variantIds", variantIds))
                    .retrieve()
                    .body(TYPE);
            return body == null ? Map.of() : body;
        } catch (RuntimeException e) {
            log.warn("inventory-service injoignable ({}), catalogue servi sans stock", e.getMessage());
            return Map.of();
        }
    }

    @Override
    public Map<Long, List<Depot>> depotsFor(List<Long> variantIds) {
        if (variantIds == null || variantIds.isEmpty()) {
            return Map.of();
        }
        try {
            Map<Long, List<Depot>> body = client.post()
                    .uri("/api/inventory/availability/warehouses")
                    .body(Map.of("variantIds", variantIds))
                    .retrieve()
                    .body(DEPOTS);
            return body == null ? Map.of() : body;
        } catch (RuntimeException e) {
            log.warn("inventory-service injoignable ({}), fiche servie sans le detail des depots", e.getMessage());
            return Map.of();
        }
    }
}

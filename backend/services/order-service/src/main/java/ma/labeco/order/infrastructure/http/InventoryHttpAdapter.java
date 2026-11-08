package ma.labeco.order.infrastructure.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.ServiceTokens;
import ma.labeco.order.application.port.InventoryPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Appelle inventory-service avec un jeton de service : ses routes de
 * réservation ne sont ouvertes ni aux clients ni à l'administration.
 *
 * <p>Comme pour les tarifs, une commande échoue si le stock n'a pas pu être
 * vérifié : on n'enregistre pas une commande qu'on ne sait pas servir.
 */
@Component
public class InventoryHttpAdapter implements InventoryPort {

    private static final Logger log = LoggerFactory.getLogger(InventoryHttpAdapter.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient client;
    private final ServiceTokens tokens;

    public InventoryHttpAdapter(@Qualifier("inventoryClient") RestClient client, ServiceTokens tokens) {
        this.client = client;
        this.tokens = tokens;
    }

    @Override
    public void reserve(long orderId, List<StockLine> lines) {
        call("réserver le stock de", orderId, http -> http.put()
                .uri("/api/inventory/internal/orders/{id}/reservation", orderId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue())
                .body(Map.of("lines", lines))
                .retrieve()
                .toBodilessEntity());
    }

    @Override
    public void release(long orderId) {
        call("libérer le stock de", orderId, http -> http.delete()
                .uri("/api/inventory/internal/orders/{id}/reservation", orderId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue())
                .retrieve()
                .toBodilessEntity());
    }

    @Override
    public void ship(long orderId, List<StockLine> lines) {
        call("retirer du stock", orderId, http -> http.post()
                .uri("/api/inventory/internal/orders/{id}/shipment", orderId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.issue())
                .body(Map.of("lines", lines))
                .retrieve()
                .toBodilessEntity());
    }

    private void call(String action, long orderId, Consumer<RestClient> request) {
        try {
            request.accept(client);
        } catch (HttpClientErrorException.Conflict e) {
            throw shortStock(e);
        } catch (RuntimeException e) {
            log.warn("inventory-service : impossible de {} la commande {} ({})", action, orderId, e.getMessage());
            throw new BusinessException("INVENTORY_UNAVAILABLE",
                    "Le stock n'a pas pu être mis à jour : rien n'a été enregistré. Réessayez dans un instant.");
        }
    }

    /** 409 d'inventory-service : { code: INSUFFICIENT_STOCK, variantId, available, requested }. */
    private static RuntimeException shortStock(HttpClientErrorException e) {
        try {
            JsonNode body = JSON.readTree(e.getResponseBodyAsString());
            if ("INSUFFICIENT_STOCK".equals(body.path("code").asText())) {
                return new ShortStock(body.path("variantId").asLong(), body.path("available").asInt(),
                        body.path("requested").asInt());
            }
        } catch (Exception unreadable) {
            log.warn("réponse 409 d'inventory-service illisible : {}", unreadable.getMessage());
        }
        return new BusinessException("INVENTORY_UNAVAILABLE",
                "Le stock n'a pas pu être mis à jour : rien n'a été enregistré. Réessayez dans un instant.");
    }
}

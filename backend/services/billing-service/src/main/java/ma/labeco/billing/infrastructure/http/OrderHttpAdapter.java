package ma.labeco.billing.infrastructure.http;

import ma.labeco.billing.application.port.OrderPort;
import ma.labeco.common.core.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Lit la commande a facturer dans order-service, avec le jeton de
 * l'administrateur. Sans reponse fiable, pas de facture : une piece comptable
 * ne s'emet pas sur des donnees incompletes.
 */
@Component
public class OrderHttpAdapter implements OrderPort {

    private static final Logger log = LoggerFactory.getLogger(OrderHttpAdapter.class);

    private final RestClient client;

    public OrderHttpAdapter(@Qualifier("orderClient") RestClient client) {
        this.client = client;
    }

    @Override
    public OrderToInvoice orderToInvoice(long orderId, String bearerToken) {
        try {
            OrderToInvoice order = client.get()
                    .uri("/api/orders/{id}/billing", orderId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                    .retrieve()
                    .body(OrderToInvoice.class);
            if (order == null) {
                throw unavailable();
            }
            return order;
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                throw new BusinessException("ORDER_NOT_FOUND", "Commande introuvable : " + orderId);
            }
            log.warn("order-service refuse la lecture de la commande {} : {}", orderId, e.getStatusCode());
            throw new BusinessException("FORBIDDEN", "La commande n'a pas pu être lue avec ce compte.");
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("order-service injoignable ({}), facture non emise", e.getMessage());
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException("ORDER_SERVICE_UNAVAILABLE",
                "Le service commandes ne répond pas : la facture n'a pas été émise. Réessayez dans un instant.");
    }
}

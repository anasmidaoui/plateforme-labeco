package ma.labeco.catalog.application.port;

import java.util.List;

/** Commandes du client, lues dans order-service avec SON jeton. */
public interface OrderPort {

    /**
     * Parmi {@code refs}, celles qu'une commande livrée a apportées au
     * laboratoire du client.
     *
     * @throws ma.labeco.common.core.BusinessException REVIEWS_UNAVAILABLE si
     *     order-service ne répond pas : sans réponse, on ne peut rien affirmer
     */
    List<String> deliveredRefs(String bearerToken, List<String> refs);
}

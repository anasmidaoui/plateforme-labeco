package ma.labeco.order.application.port;

import java.math.BigDecimal;
import java.util.List;
import ma.labeco.order.domain.LinePricing.Tier;

/**
 * Tarifs de reference, fournis par catalog-service (qui les tient de
 * pricing-service). Seule source de prix d'une commande : jamais le navigateur.
 */
public interface CatalogPort {

    /**
     * @return les references connues et actives ; une reference absente de la
     *     reponse n'existe pas (ou plus) au catalogue
     */
    List<PricedVariant> pricedVariants(List<String> refs);

    /**
     * @param variantId identifiant de la variante chez catalog-service, cle du stock
     *     chez inventory-service
     * @param price null si pricing-service n'a pas pu repondre
     */
    record PricedVariant(String ref, String variantId, String name, BigDecimal price, List<Tier> priceTiers) {
    }
}

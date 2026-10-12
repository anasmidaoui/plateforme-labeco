package ma.labeco.catalog.application.port;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Accès aux tarifs, détenus par pricing-service.
 *
 * <p>Déclaré en port : aujourd'hui l'implémentation appelle le service en HTTP,
 * une fois par page de résultats et non une fois par ligne. Le jour où
 * catalog-service maintiendra un modèle de lecture alimenté par les événements
 * {@code PriceChanged}, seul l'adaptateur change.
 */
public interface PricingPort {

    /** Tarifs des variantes demandées. Une variante sans prix est absente de la carte. */
    Map<Long, Price> pricesFor(List<Long> variantIds);

    record Tier(int minQty, BigDecimal unitPrice) {
    }

    record Price(BigDecimal amountHt, List<Tier> tiers) {
    }
}

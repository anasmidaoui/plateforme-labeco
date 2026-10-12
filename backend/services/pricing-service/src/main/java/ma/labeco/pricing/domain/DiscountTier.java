package ma.labeco.pricing.domain;

import java.math.BigDecimal;

/**
 * Palier d'un bareme degressif : a partir de {@code minQty} unites, la remise
 * {@code discountPct} (en points de pourcentage) s'applique.
 */
public record DiscountTier(int minQty, BigDecimal discountPct) {

    public DiscountTier {
        if (minQty < 1) {
            throw new IllegalArgumentException("minQty doit valoir au moins 1");
        }
        if (discountPct.signum() < 0 || discountPct.compareTo(BigDecimal.valueOf(100)) >= 0) {
            throw new IllegalArgumentException("Remise hors bornes : " + discountPct);
        }
    }

    public static DiscountTier of(int minQty, String discountPct) {
        return new DiscountTier(minQty, new BigDecimal(discountPct));
    }
}

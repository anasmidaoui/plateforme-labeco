package ma.labeco.pricing.domain;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Bareme degressif : la remise consentie croit par paliers de quantite.
 *
 * <p>Le bareme standard B2B est 1 / 5 / 10 / 25 unites pour 0 / -4 / -9 / -14 %.
 * Il est stocke en base ({@code discount_scale_tier}) et non code en dur, pour
 * que le commerce puisse l'ajuster sans livraison.
 */
public record DiscountScale(String code, List<DiscountTier> tiers) {

    public DiscountScale {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(tiers, "tiers");
        if (tiers.isEmpty()) {
            throw new IllegalArgumentException("Un bareme comporte au moins un palier");
        }
        tiers = tiers.stream()
                .sorted(Comparator.comparingInt(DiscountTier::minQty))
                .toList();
    }

    /**
     * Remise applicable a une quantite : celle du palier le plus eleve que la
     * quantite atteint. Une quantite inferieure au premier palier ne donne
     * droit a aucune remise.
     */
    public BigDecimal discountFor(int quantity) {
        if (quantity < 1) {
            throw new IllegalArgumentException("Quantite invalide : " + quantity);
        }
        BigDecimal applicable = BigDecimal.ZERO;
        for (DiscountTier tier : tiers) {
            if (quantity >= tier.minQty()) {
                applicable = tier.discountPct();
            } else {
                break;
            }
        }
        return applicable;
    }
}

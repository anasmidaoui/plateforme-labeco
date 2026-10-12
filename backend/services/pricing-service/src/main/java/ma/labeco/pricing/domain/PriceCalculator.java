package ma.labeco.pricing.domain;

import java.math.BigDecimal;
import java.util.List;
import ma.labeco.common.core.Money;

/**
 * Calcul du prix effectif d'une ligne.
 *
 * <p>Sans dependance a Spring ni a JPA : ces regles se testent sans base et
 * sans contexte applicatif.
 */
public final class PriceCalculator {

    private PriceCalculator() {
    }

    /**
     * Prix unitaire apres remise de volume.
     */
    public static Money unitPrice(Money basePrice, DiscountScale scale, int quantity) {
        BigDecimal discount = scale.discountFor(quantity);
        return basePrice.minusPercent(discount);
    }

    /**
     * Total d'une ligne : prix unitaire degressif multiplie par la quantite.
     */
    public static Money lineTotal(Money basePrice, DiscountScale scale, int quantity) {
        return unitPrice(basePrice, scale, quantity).times(quantity);
    }

    /**
     * Bareme rendu sous la forme attendue par la fiche produit : un prix
     * unitaire affiche par palier.
     */
    public static List<TierPrice> tierPrices(Money basePrice, DiscountScale scale) {
        return scale.tiers().stream()
                .map(tier -> new TierPrice(
                        tier.minQty(),
                        basePrice.minusPercent(tier.discountPct()),
                        tier.discountPct()))
                .toList();
    }

    /**
     * Economie realisee par rapport au prix de base, pour la quantite donnee.
     */
    public static Money volumeSaving(Money basePrice, DiscountScale scale, int quantity) {
        Money withoutDiscount = basePrice.times(quantity);
        return withoutDiscount.minus(lineTotal(basePrice, scale, quantity));
    }

    /** Un palier tel qu'affiche dans le tableau « barème de cotation par volume ». */
    public record TierPrice(int minQty, Money unitPrice, BigDecimal discountPct) {
    }
}

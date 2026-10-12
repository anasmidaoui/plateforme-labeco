package ma.labeco.order.domain;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/**
 * Prix unitaire d'une ligne selon le bareme degressif.
 *
 * <p>Meme regle que le panier du front (cart-service.ts, repriceLine) : le
 * palier le plus haut atteint par la quantite, sinon le prix de base. Si les
 * deux divergeaient, chaque commande serait refusee pour « prix modifie ».
 */
public final class LinePricing {

    /** Ecart tolere entre le prix affiche et le prix verifie : l'arrondi au centime. */
    private static final BigDecimal TOLERANCE = new BigDecimal("0.005");

    private LinePricing() {
    }

    public record Tier(int minQty, BigDecimal unitPrice) {
    }

    public static BigDecimal unitPrice(BigDecimal basePrice, List<Tier> tiers, int quantity) {
        return tiers.stream()
                .filter(tier -> quantity >= tier.minQty())
                .max(Comparator.comparingInt(Tier::minQty))
                .map(Tier::unitPrice)
                .orElse(basePrice);
    }

    public static boolean samePrice(BigDecimal shown, BigDecimal verified) {
        return shown.subtract(verified).abs().compareTo(TOLERANCE) <= 0;
    }
}

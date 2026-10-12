package ma.labeco.pricing.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import ma.labeco.common.core.BusinessException;

/** Saisie d'un prix par l'administration. */
public final class PriceRules {

    /** Au-dela, c'est presque surement une faute de frappe (un zero de trop). */
    static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999.99");

    private PriceRules() {
    }

    /**
     * Prix HT valide, au centime. Un prix nul est refuse : sur un catalogue
     * B2B, un article a 0 DH serait commande a 0 DH — order-service prend le
     * tarif pour argent comptant.
     */
    public static BigDecimal amount(BigDecimal value) {
        if (value == null || value.signum() <= 0) {
            throw new BusinessException("INVALID_PRICE", "Le prix HT doit être supérieur à zéro.");
        }
        if (value.scale() > 2 && value.stripTrailingZeros().scale() > 2) {
            throw new BusinessException("INVALID_PRICE", "Le prix HT se saisit au centime près.");
        }
        if (value.compareTo(MAX_AMOUNT) > 0) {
            throw new BusinessException("INVALID_PRICE", "Prix HT trop élevé : vérifiez la saisie.");
        }
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }
}

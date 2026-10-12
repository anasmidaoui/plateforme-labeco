package ma.labeco.billing.domain;

import java.time.LocalDate;
import java.util.Map;
import ma.labeco.common.core.BusinessException;

/**
 * Echeance d'une facture selon le mode de reglement choisi a la commande.
 *
 * <ul>
 *   <li>compte B2B : 30 jours, comme annonce dans l'espace client ;</li>
 *   <li>bon de commande administratif : 60 jours, le delai par defaut de la
 *       loi 69-21 sur les delais de paiement ;</li>
 *   <li>virement et carte : payables a reception.</li>
 * </ul>
 */
public final class PaymentTerms {

    private static final Map<String, Integer> DAYS = Map.of(
            "compte-30j", 30,
            "bon-de-commande", 60,
            "virement", 0,
            "carte", 0);

    private PaymentTerms() {
    }

    public static LocalDate dueDate(String paymentMethod, LocalDate issuedOn) {
        Integer days = DAYS.get(paymentMethod);
        if (days == null) {
            throw new BusinessException("UNKNOWN_PAYMENT_METHOD",
                    "Mode de règlement inconnu sur la commande : " + paymentMethod);
        }
        return issuedOn.plusDays(days);
    }
}

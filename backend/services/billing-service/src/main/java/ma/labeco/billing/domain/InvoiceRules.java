package ma.labeco.billing.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import ma.labeco.common.core.BusinessException;

/**
 * Ce qu'on verifie avant d'emettre une facture. Fonctions pures, sans base ni
 * HTTP : testees en quelques millisecondes.
 */
public final class InvoiceRules {

    /** On facture ce qui est parti : la marchandise expediee ou livree. */
    static final Set<String> INVOICEABLE = Set.of("expediee", "livree");

    /** Ecart tolere entre deux totaux : l'arrondi au centime. */
    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    private InvoiceRules() {
    }

    /** « FAC-2026-00042 » : annee d'emission puis numero continu dans l'annee. */
    public static String number(int year, int sequence) {
        return "FAC-%d-%05d".formatted(year, sequence);
    }

    public static void requireInvoiceable(String orderReference, String orderStatus) {
        if (!INVOICEABLE.contains(orderStatus)) {
            throw new BusinessException("ORDER_NOT_INVOICEABLE",
                    "La commande %s n'est pas encore expédiée : elle sera facturable à l'expédition."
                            .formatted(orderReference));
        }
    }

    /** Totaux d'une commande, tels que recopies sur la facture. */
    public record Totals(BigDecimal subtotalHt, BigDecimal volumeDiscount, BigDecimal shippingHt,
                         BigDecimal totalHt, BigDecimal vatAmount, BigDecimal totalTtc) {
    }

    /**
     * Une facture recopie les totaux de la commande sans les recalculer. On
     * verifie neanmoins qu'ils tiennent ensemble — lignes, remise, port, TVA :
     * une piece comptable incoherente ne doit pas sortir, meme si l'erreur
     * vient d'ailleurs.
     */
    public static void requireConsistent(String orderReference, Totals totals, List<BigDecimal> lineTotals) {
        BigDecimal lines = lineTotals.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean consistent = lineTotals.size() > 0
                && close(totals.subtotalHt().subtract(totals.volumeDiscount()), lines)
                && close(lines.add(totals.shippingHt()), totals.totalHt())
                && close(totals.totalHt().add(totals.vatAmount()), totals.totalTtc());
        if (!consistent) {
            throw new BusinessException("INCONSISTENT_ORDER",
                    "Les montants de la commande %s ne concordent pas : facture non émise. Vérifiez la commande."
                            .formatted(orderReference));
        }
    }

    private static boolean close(BigDecimal a, BigDecimal b) {
        return a.subtract(b).abs().compareTo(TOLERANCE) <= 0;
    }
}

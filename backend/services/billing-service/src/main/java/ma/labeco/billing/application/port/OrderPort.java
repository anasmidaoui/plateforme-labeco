package ma.labeco.billing.application.port;

import java.math.BigDecimal;
import java.util.List;

/**
 * Commande a facturer, lue dans order-service. L'appel porte le jeton de
 * l'administrateur qui emet la facture : order-service applique ses propres
 * regles d'acces, billing-service n'a pas de passe-droit.
 */
public interface OrderPort {

    OrderToInvoice orderToInvoice(long orderId, String bearerToken);

    /** Meme forme que BillingData d'order-service. */
    record OrderToInvoice(
            long id,
            String reference,
            Long organizationId,
            String status,
            String paymentMethod,
            String purchaseOrderNumber,
            String billingCompany,
            String billingIce,
            String billingAddress,
            String billingCity,
            BigDecimal subtotalHt,
            BigDecimal volumeDiscount,
            BigDecimal shippingHt,
            BigDecimal totalHt,
            BigDecimal vatAmount,
            BigDecimal totalTtc,
            List<Line> lines) {
    }

    record Line(String ref, String name, int quantity, BigDecimal unitPriceHt, BigDecimal taxRate,
                BigDecimal lineTotalHt) {
    }
}

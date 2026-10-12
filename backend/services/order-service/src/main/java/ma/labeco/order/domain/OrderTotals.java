package ma.labeco.order.domain;

import ma.labeco.common.core.Money;

/**
 * Totaux d'une commande, dans l'ordre ou ils apparaissent sur le recapitulatif
 * du tunnel de commande.
 *
 * @param itemCount      nombre d'articles, quantites cumulees
 * @param subtotalHt     somme des lignes avant remise de volume
 * @param volumeDiscount remise degressive obtenue
 * @param shippingHt     frais de port (zero au-dela du franco)
 * @param totalHt        base taxable : subtotal - remise + port
 * @param vatAmount      TVA due
 * @param totalTtc       montant a regler
 */
public record OrderTotals(
        int itemCount,
        Money subtotalHt,
        Money volumeDiscount,
        Money shippingHt,
        Money totalHt,
        Money vatAmount,
        Money totalTtc) {
}

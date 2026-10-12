package ma.labeco.order.domain;

import java.math.BigDecimal;
import java.util.List;
import ma.labeco.common.core.Money;

/**
 * Calcul des totaux d'une commande.
 *
 * <p>Regles reprises telles quelles du front (cart-service.ts) : TVA marocaine
 * a 20 %, franco de port au-dela de 3 000 DH HT, sinon 180 DH. Les seuils sont
 * injectes plutot que codes en dur — ils vivent dans la table
 * {@code shipping_rule} et evoluent sans livraison.
 */
public final class OrderTotalsCalculator {

    private final Money freeShippingThreshold;
    private final Money flatShippingFee;
    private final BigDecimal vatRate;

    public OrderTotalsCalculator(Money freeShippingThreshold, Money flatShippingFee, BigDecimal vatRate) {
        this.freeShippingThreshold = freeShippingThreshold;
        this.flatShippingFee = flatShippingFee;
        this.vatRate = vatRate;
    }

    /** Configuration par defaut du marche marocain. */
    public static OrderTotalsCalculator moroccanDefault() {
        return new OrderTotalsCalculator(
                Money.mad("3000"),
                Money.mad("180"),
                new BigDecimal("0.20"));
    }

    public OrderTotals compute(List<OrderLineInput> lines) {
        Money subtotal = Money.zeroMad();
        Money discounted = Money.zeroMad();
        int itemCount = 0;

        for (OrderLineInput line : lines) {
            subtotal = subtotal.plus(line.basePriceHt().times(line.quantity()));
            discounted = discounted.plus(line.effectiveUnitPriceHt().times(line.quantity()));
            itemCount += line.quantity();
        }

        Money volumeDiscount = subtotal.minus(discounted);

        // Le franco s'apprecie sur le montant REMISE, pas sur le brut : un
        // client ne doit pas franchir le seuil grace a une remise qu'il ne paie
        // pas.
        Money shipping = discounted.isGreaterThanOrEqual(freeShippingThreshold)
                ? Money.zeroMad()
                : flatShippingFee;

        Money totalHt = discounted.plus(shipping);
        Money vat = totalHt.times(vatRate);
        Money totalTtc = totalHt.plus(vat);

        return new OrderTotals(itemCount, subtotal, volumeDiscount, shipping, totalHt, vat, totalTtc);
    }

    /**
     * Ligne soumise au calcul. Les deux prix sont fournis par le service de
     * tarification : la commande ne recalcule jamais un bareme elle-meme.
     */
    public record OrderLineInput(String ref, int quantity, Money basePriceHt, Money effectiveUnitPriceHt) {

        public OrderLineInput {
            if (quantity < 1) {
                throw new IllegalArgumentException("Quantite invalide pour " + ref + " : " + quantity);
            }
        }
    }
}

package ma.labeco.common.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Montant monetaire. Jamais de {@code double} : les arrondis binaires font
 * deriver les totaux de facture.
 *
 * <p>Tous les montants sont normalises a deux decimales en arrondi commercial
 * (HALF_UP), ce qui correspond a la regle de facturation marocaine.
 */
public record Money(BigDecimal amount, String currency) implements Comparable<Money> {

    public static final String MAD = "MAD";
    public static final int SCALE = 2;

    public Money {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        amount = amount.setScale(SCALE, RoundingMode.HALF_UP);
    }

    public static Money of(BigDecimal amount, String currency) {
        return new Money(amount, currency);
    }

    public static Money mad(BigDecimal amount) {
        return new Money(amount, MAD);
    }

    public static Money mad(String amount) {
        return new Money(new BigDecimal(amount), MAD);
    }

    public static Money zero(String currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    public static Money zeroMad() {
        return zero(MAD);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.subtract(other.amount), currency);
    }

    public Money times(int factor) {
        return new Money(amount.multiply(BigDecimal.valueOf(factor)), currency);
    }

    /**
     * Applique un pourcentage de remise. {@code discountPct} est exprime en
     * points de pourcentage : 14 signifie -14 %.
     */
    public Money minusPercent(BigDecimal discountPct) {
        BigDecimal factor = BigDecimal.ONE.subtract(
                discountPct.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
        return new Money(amount.multiply(factor), currency);
    }

    /**
     * Applique un taux. {@code rate} est un coefficient : 0.20 pour la TVA a 20 %.
     */
    public Money times(BigDecimal rate) {
        return new Money(amount.multiply(rate), currency);
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    public boolean isGreaterThan(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount) > 0;
    }

    public boolean isGreaterThanOrEqual(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount) >= 0;
    }

    @Override
    public int compareTo(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount);
    }

    private void requireSameCurrency(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException(
                    "Devises incompatibles : " + currency + " et " + other.currency);
        }
    }

    @Override
    public String toString() {
        return amount.toPlainString() + " " + currency;
    }
}

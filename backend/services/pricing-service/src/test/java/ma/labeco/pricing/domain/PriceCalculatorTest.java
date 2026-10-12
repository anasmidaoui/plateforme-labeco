package ma.labeco.pricing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import ma.labeco.common.core.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PriceCalculatorTest {

    /** Le bareme standard B2B : 1 / 5 / 10 / 25 pour 0 / -4 / -9 / -14 %. */
    private static final DiscountScale STANDARD = new DiscountScale("STANDARD_B2B", List.of(
            DiscountTier.of(1, "0"),
            DiscountTier.of(5, "4"),
            DiscountTier.of(10, "9"),
            DiscountTier.of(25, "14")));

    private static final Money ACETONITRILE = Money.mad("420");

    @Test
    @DisplayName("sous le premier palier, aucune remise")
    void noDiscountBelowFirstTier() {
        assertThat(PriceCalculator.unitPrice(ACETONITRILE, STANDARD, 1))
                .isEqualTo(Money.mad("420.00"));
        assertThat(PriceCalculator.unitPrice(ACETONITRILE, STANDARD, 4))
                .isEqualTo(Money.mad("420.00"));
    }

    @Test
    @DisplayName("chaque palier applique sa remise, y compris a la quantite pivot")
    void appliesTierDiscount() {
        assertThat(PriceCalculator.unitPrice(ACETONITRILE, STANDARD, 5))
                .isEqualTo(Money.mad("403.20"));
        assertThat(PriceCalculator.unitPrice(ACETONITRILE, STANDARD, 10))
                .isEqualTo(Money.mad("382.20"));
        assertThat(PriceCalculator.unitPrice(ACETONITRILE, STANDARD, 25))
                .isEqualTo(Money.mad("361.20"));
    }

    @Test
    @DisplayName("entre deux paliers, c'est le palier inferieur qui s'applique")
    void staysOnLowerTierBetweenSteps() {
        assertThat(PriceCalculator.unitPrice(ACETONITRILE, STANDARD, 9))
                .isEqualTo(Money.mad("403.20"));
        assertThat(PriceCalculator.unitPrice(ACETONITRILE, STANDARD, 24))
                .isEqualTo(Money.mad("382.20"));
    }

    @Test
    @DisplayName("au-dela du dernier palier, la remise reste plafonnee")
    void capsAtLastTier() {
        assertThat(PriceCalculator.unitPrice(ACETONITRILE, STANDARD, 1000))
                .isEqualTo(Money.mad("361.20"));
    }

    @Test
    @DisplayName("le total de ligne multiplie le prix degressif par la quantite")
    void lineTotalUsesDiscountedPrice() {
        assertThat(PriceCalculator.lineTotal(ACETONITRILE, STANDARD, 10))
                .isEqualTo(Money.mad("3822.00"));
    }

    @Test
    @DisplayName("l'economie de volume est la difference avec le prix plein")
    void volumeSaving() {
        // 10 x 420 = 4200 sans remise, 3822 avec : 378 DH economises
        assertThat(PriceCalculator.volumeSaving(ACETONITRILE, STANDARD, 10))
                .isEqualTo(Money.mad("378.00"));
    }

    @Test
    @DisplayName("le bareme affiche restitue un prix par palier")
    void tierPrices() {
        List<PriceCalculator.TierPrice> tiers = PriceCalculator.tierPrices(ACETONITRILE, STANDARD);

        assertThat(tiers).hasSize(4);
        assertThat(tiers.get(0).unitPrice()).isEqualTo(Money.mad("420.00"));
        assertThat(tiers.get(3).unitPrice()).isEqualTo(Money.mad("361.20"));
        assertThat(tiers.get(3).minQty()).isEqualTo(25);
    }

    @Test
    @DisplayName("les paliers desordonnes sont remis en ordre")
    void tiersAreSorted() {
        DiscountScale shuffled = new DiscountScale("SHUFFLED", List.of(
                DiscountTier.of(25, "14"),
                DiscountTier.of(1, "0"),
                DiscountTier.of(10, "9"),
                DiscountTier.of(5, "4")));

        assertThat(shuffled.discountFor(10)).isEqualByComparingTo("9");
    }

    @Test
    @DisplayName("une quantite nulle ou negative est refusee")
    void rejectsInvalidQuantity() {
        assertThatThrownBy(() -> STANDARD.discountFor(0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

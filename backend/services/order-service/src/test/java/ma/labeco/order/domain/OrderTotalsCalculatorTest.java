package ma.labeco.order.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import ma.labeco.common.core.Money;
import ma.labeco.order.domain.OrderTotalsCalculator.OrderLineInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OrderTotalsCalculatorTest {

    private final OrderTotalsCalculator calculator = OrderTotalsCalculator.moroccanDefault();

    private static OrderLineInput line(String ref, int qty, String base, String effective) {
        return new OrderLineInput(ref, qty, Money.mad(base), Money.mad(effective));
    }

    @Test
    @DisplayName("sous le franco, les frais de port fixes s'appliquent")
    void chargesShippingBelowThreshold() {
        OrderTotals totals = calculator.compute(List.of(
                line("CHEM-ACN-025", 1, "420", "420")));

        assertThat(totals.itemCount()).isEqualTo(1);
        assertThat(totals.subtotalHt()).isEqualTo(Money.mad("420.00"));
        assertThat(totals.shippingHt()).isEqualTo(Money.mad("180.00"));
        assertThat(totals.totalHt()).isEqualTo(Money.mad("600.00"));
        assertThat(totals.vatAmount()).isEqualTo(Money.mad("120.00"));
        assertThat(totals.totalTtc()).isEqualTo(Money.mad("720.00"));
    }

    @Test
    @DisplayName("au-dela de 3 000 DH HT, le port est offert")
    void freeShippingAboveThreshold() {
        OrderTotals totals = calculator.compute(List.of(
                line("EQ-CENT-15K", 1, "18900", "18900")));

        assertThat(totals.shippingHt()).isEqualTo(Money.mad("0.00"));
        assertThat(totals.totalHt()).isEqualTo(Money.mad("18900.00"));
        assertThat(totals.totalTtc()).isEqualTo(Money.mad("22680.00"));
    }

    @Test
    @DisplayName("le seuil du franco est inclusif : 3 000 DH pile suffit")
    void thresholdIsInclusive() {
        OrderTotals totals = calculator.compute(List.of(
                line("REF-3000", 1, "3000", "3000")));

        assertThat(totals.shippingHt()).isEqualTo(Money.mad("0.00"));
    }

    @Test
    @DisplayName("la remise de volume est isolee dans son propre total")
    void reportsVolumeDiscount() {
        // 10 unites a 420 remisees a 382,20 : 4 200 brut, 3 822 net
        OrderTotals totals = calculator.compute(List.of(
                line("CHEM-ACN-025", 10, "420", "382.20")));

        assertThat(totals.subtotalHt()).isEqualTo(Money.mad("4200.00"));
        assertThat(totals.volumeDiscount()).isEqualTo(Money.mad("378.00"));
        assertThat(totals.shippingHt()).isEqualTo(Money.mad("0.00"));
        assertThat(totals.totalHt()).isEqualTo(Money.mad("3822.00"));
    }

    @Test
    @DisplayName("le franco s'apprecie sur le montant remise, pas sur le brut")
    void thresholdUsesDiscountedAmount() {
        // 3 100 DH brut mais 2 900 DH apres remise : le port reste du.
        OrderTotals totals = calculator.compute(List.of(
                line("REF-X", 10, "310", "290")));

        assertThat(totals.subtotalHt()).isEqualTo(Money.mad("3100.00"));
        assertThat(totals.shippingHt()).isEqualTo(Money.mad("180.00"));
    }

    @Test
    @DisplayName("plusieurs lignes se cumulent correctement")
    void aggregatesMultipleLines() {
        OrderTotals totals = calculator.compute(List.of(
                line("CHEM-ACN-025", 2, "420", "420"),
                line("EPI-GLV-100B", 5, "85", "81.60"),
                line("VER-FIOLE-100", 1, "180", "180")));

        // 840 + 408 + 180 = 1 428
        assertThat(totals.itemCount()).isEqualTo(8);
        assertThat(totals.totalHt()).isEqualTo(Money.mad("1608.00")); // 1428 + 180 de port
        assertThat(totals.vatAmount()).isEqualTo(Money.mad("321.60"));
    }

    @Test
    @DisplayName("un panier vide donne des totaux nuls et le port fixe")
    void emptyCart() {
        OrderTotals totals = calculator.compute(List.of());

        assertThat(totals.itemCount()).isZero();
        assertThat(totals.subtotalHt()).isEqualTo(Money.zeroMad());
        assertThat(totals.totalTtc()).isEqualTo(Money.mad("216.00"));
    }
}

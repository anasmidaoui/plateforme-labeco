package ma.labeco.order.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import ma.labeco.order.domain.LinePricing.Tier;
import org.junit.jupiter.api.Test;

/** Doit rester identique a repriceLine du panier (frontend/src/core/services/cart-service.ts). */
class LinePricingTest {

    private static final BigDecimal BASE = new BigDecimal("100.00");
    // Desordonne expres : le front trie, le serveur aussi.
    private static final List<Tier> TIERS = List.of(
            new Tier(25, new BigDecimal("90.00")),
            new Tier(1, new BigDecimal("100.00")),
            new Tier(10, new BigDecimal("95.00")));

    @Test
    void appliqueLePalierLePlusHautAtteint() {
        assertThat(LinePricing.unitPrice(BASE, TIERS, 1)).isEqualByComparingTo("100.00");
        assertThat(LinePricing.unitPrice(BASE, TIERS, 9)).isEqualByComparingTo("100.00");
        assertThat(LinePricing.unitPrice(BASE, TIERS, 10)).isEqualByComparingTo("95.00");
        assertThat(LinePricing.unitPrice(BASE, TIERS, 24)).isEqualByComparingTo("95.00");
        assertThat(LinePricing.unitPrice(BASE, TIERS, 500)).isEqualByComparingTo("90.00");
    }

    @Test
    void sansBaremeLePrixDeBaseSApplique() {
        assertThat(LinePricing.unitPrice(BASE, List.of(), 50)).isEqualByComparingTo("100.00");
    }

    @Test
    void tolereLArrondiAuCentimeMaisPasPlus() {
        assertThat(LinePricing.samePrice(new BigDecimal("95.00"), new BigDecimal("95.004"))).isTrue();
        assertThat(LinePricing.samePrice(new BigDecimal("94.99"), new BigDecimal("95.00"))).isFalse();
        assertThat(LinePricing.samePrice(new BigDecimal("0.01"), new BigDecimal("95.00"))).isFalse();
    }
}

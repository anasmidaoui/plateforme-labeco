package ma.labeco.pricing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import ma.labeco.common.core.BusinessException;
import org.junit.jupiter.api.Test;

class PriceRulesTest {

    @Test
    void rameneLePrixAuCentime() {
        assertThat(PriceRules.amount(new BigDecimal("95"))).isEqualTo(new BigDecimal("95.00"));
        assertThat(PriceRules.amount(new BigDecimal("95.500"))).isEqualTo(new BigDecimal("95.50"));
    }

    @Test
    void refuseUnPrixNulNegatifOuAbsent() {
        assertThatThrownBy(() -> PriceRules.amount(BigDecimal.ZERO)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> PriceRules.amount(new BigDecimal("-3"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> PriceRules.amount(null)).isInstanceOf(BusinessException.class);
    }

    @Test
    void refuseLesFractionsDeCentimeEtLesMontantsAberrants() {
        assertThatThrownBy(() -> PriceRules.amount(new BigDecimal("95.001")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("centime");
        assertThatThrownBy(() -> PriceRules.amount(new BigDecimal("10000000")))
                .isInstanceOf(BusinessException.class);
    }
}

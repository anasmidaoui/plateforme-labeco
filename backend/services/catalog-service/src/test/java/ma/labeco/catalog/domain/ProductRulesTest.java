package ma.labeco.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import ma.labeco.common.core.BusinessException;
import org.junit.jupiter.api.Test;

class ProductRulesTest {

    @Test
    void accepteUnCasDontLeChiffreDeControleEstJuste() {
        assertThat(ProductRules.cas("75-05-8")).isEqualTo("75-05-8");      // acetonitrile
        assertThat(ProductRules.cas(" 7732-18-5 ")).isEqualTo("7732-18-5"); // eau
        assertThat(ProductRules.cas("64-17-5")).isEqualTo("64-17-5");      // ethanol
        assertThat(ProductRules.cas("  ")).isNull();
    }

    @Test
    void refuseUnCasMalFormeOuFaux() {
        assertThatThrownBy(() -> ProductRules.cas("75-05-9"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("chiffre de contrôle");
        assertThatThrownBy(() -> ProductRules.cas("75058")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ProductRules.cas("7-05-8")).isInstanceOf(BusinessException.class);
    }

    @Test
    void nettoieUneListeSaisieLigneALigne() {
        assertThat(ProductRules.cleanList(Arrays.asList(" HPLC ", "", null, "hplc", "Gradient"), 5, "Mots-clés"))
                .containsExactly("HPLC", "Gradient");
        assertThat(ProductRules.cleanList(null, 5, "Mots-clés")).isEmpty();
        assertThatThrownBy(() -> ProductRules.cleanList(List.of("a", "b", "c"), 2, "Points forts"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Points forts : 2 au plus");
    }

    @Test
    void fabriqueUnSlugLisible() {
        assertThat(ProductRules.slugOf("Acétonitrile HPLC 2,5 L")).isEqualTo("acetonitrile-hplc-2-5-l");
        assertThat(ProductRules.slugOf("—")).isEqualTo("produit");
        assertThat(ProductRules.slugOf("x".repeat(120))).hasSize(80);
    }
}

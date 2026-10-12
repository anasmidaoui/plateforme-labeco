package ma.labeco.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SlugsTest {

    @Test
    void retireAccentsEtPonctuation() {
        assertThat(Slugs.of("Laboratoire d'Analyses Médicales Al Madina"))
                .isEqualTo("laboratoire-d-analyses-medicales-al-madina");
        assertThat(Slugs.of("  CHU Ibn Rochd — Pôle R&D  ")).isEqualTo("chu-ibn-rochd-pole-r-d");
    }

    @Test
    void neRendJamaisUnSlugVide() {
        assertThat(Slugs.of("—")).isEqualTo("laboratoire");
        assertThat(Slugs.of(null)).isEqualTo("laboratoire");
    }
}

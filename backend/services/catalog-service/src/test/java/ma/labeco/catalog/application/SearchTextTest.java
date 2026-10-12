package ma.labeco.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SearchTextTest {

    @Test
    void chaqueMotDevientUnPrefixe() {
        assertThat(SearchText.prefixQuery("gants nitr")).isEqualTo("gants:* & nitr:*");
    }

    @Test
    void laSyntaxeTsqueryNePeutPasEtreInjectee() {
        assertThat(SearchText.prefixQuery("a & b | !c:* ('x')")).isEqualTo("a:* & b:* & c:* & x:*");
        assertThat(SearchText.prefixQuery("--- ")).isEmpty();
        assertThat(SearchText.prefixQuery(null)).isEmpty();
    }

    @Test
    void unCasEstDecoupeEnSesTroisGroupes() {
        assertThat(SearchText.prefixQuery("75-05-8")).isEqualTo("75:* & 05:* & 8:*");
    }

    @Test
    void normaliseCommeUnaccentLower() {
        assertThat(SearchText.normalize("  Acétonitrile HPLC ")).isEqualTo("acetonitrile hplc");
    }

    @Test
    void echappeLesJokersLike() {
        assertThat(SearchText.escapeLike("100%_a\\b")).isEqualTo("100\\%\\_a\\\\b");
    }
}

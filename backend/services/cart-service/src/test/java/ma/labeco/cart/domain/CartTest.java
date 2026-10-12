package ma.labeco.cart.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import ma.labeco.common.core.BusinessException;
import org.junit.jupiter.api.Test;

class CartTest {

    private static final Instant NOW = Instant.parse("2026-10-09T08:00:00Z");

    private static String codeOf(Runnable call) {
        try {
            call.run();
        } catch (BusinessException e) {
            return e.getCode();
        }
        throw new AssertionError("une BusinessException etait attendue");
    }

    @Test
    void ajouterUneReferencePresenteCumuleLesQuantitesSansChangerLOrdre() {
        Cart cart = Cart.empty()
                .add("112-4193", 2, NOW)
                .add("CHEM-ACN-025", 1, NOW)
                .add(" 112-4193 ", 3, NOW);

        assertThat(cart.lines()).containsExactly(new CartLine("112-4193", 5), new CartLine("CHEM-ACN-025", 1));
        assertThat(cart.itemCount()).isEqualTo(6);
        assertThat(cart.updatedAt()).isEqualTo(NOW);
    }

    @Test
    void fixerLaQuantiteRemplaceEtZeroRetireLaLigne() {
        Cart cart = Cart.empty().add("A", 2, NOW).add("B", 1, NOW);

        assertThat(cart.set("A", 7, NOW).lines()).containsExactly(new CartLine("A", 7), new CartLine("B", 1));
        assertThat(cart.set("A", 0, NOW).lines()).containsExactly(new CartLine("B", 1));
        assertThat(cart.set("C", 4, NOW).lines()).extracting(CartLine::ref).containsExactly("A", "B", "C");
    }

    @Test
    void refuseLesQuantitesHorsBornes() {
        Cart cart = Cart.empty();
        assertThat(codeOf(() -> cart.add("A", 0, NOW))).isEqualTo("INVALID_QUANTITY");
        assertThat(codeOf(() -> cart.set("A", -1, NOW))).isEqualTo("INVALID_QUANTITY");
        assertThat(codeOf(() -> cart.set("A", CartLine.MAX_QUANTITY + 1, NOW))).isEqualTo("INVALID_QUANTITY");
    }

    @Test
    void lesAjoutsRepetesPlafonnentLaQuantiteAuLieuDeDeborder() {
        Cart cart = Cart.empty().add("A", CartLine.MAX_QUANTITY, NOW).add("A", Integer.MAX_VALUE, NOW);
        assertThat(cart.lines()).containsExactly(new CartLine("A", CartLine.MAX_QUANTITY));
    }

    @Test
    void refuseUneReferenceVideOuTropLongue() {
        assertThat(codeOf(() -> Cart.empty().add("   ", 1, NOW))).isEqualTo("INVALID_REFERENCE");
        assertThat(codeOf(() -> Cart.empty().add("x".repeat(65), 1, NOW))).isEqualTo("INVALID_REFERENCE");
        assertThat(codeOf(() -> Cart.empty().add("A\nB", 1, NOW))).isEqualTo("INVALID_REFERENCE");
    }

    @Test
    void unPanierPleinRefuseUneNouvelleReferenceMaisPasUneQuantite() {
        Cart full = Cart.of(IntStream.range(0, Cart.MAX_LINES)
                .mapToObj(i -> new CartLine("REF-" + i, 1)).toList(), NOW);

        assertThat(codeOf(() -> full.add("NOUVELLE", 1, NOW))).isEqualTo("CART_FULL");
        assertThat(full.add("REF-0", 1, NOW).lines().get(0).quantity()).isEqualTo(2);
    }

    @Test
    void laFusionAdditionneLesQuantitesEtAjouteLesNouvellesReferences() {
        Cart account = Cart.empty().add("A", 1, NOW).add("B", 2, NOW);
        Cart guest = Cart.empty().add("B", 3, NOW).add("C", 1, NOW);

        Cart merged = account.merge(guest, NOW);

        assertThat(merged.lines()).containsExactly(
                new CartLine("A", 1), new CartLine("B", 5), new CartLine("C", 1));
    }

    @Test
    void laFusionEcarteLeSurplusPlutotQueDEchouer() {
        Cart full = Cart.of(IntStream.range(0, Cart.MAX_LINES)
                .mapToObj(i -> new CartLine("REF-" + i, 1)).toList(), NOW);
        Cart guest = Cart.empty().add("REF-0", 2, NOW).add("EN-TROP", 1, NOW);

        Cart merged = full.merge(guest, NOW);

        assertThat(merged.lines()).hasSize(Cart.MAX_LINES);
        assertThat(merged.lines().get(0)).isEqualTo(new CartLine("REF-0", 3));
        assertThat(merged.lines()).extracting(CartLine::ref).doesNotContain("EN-TROP");
    }

    @Test
    void remplacerLeContenuCumuleLesDoublons() {
        Cart cart = Cart.of(List.of(new CartLine("A", 1), new CartLine("A", 2), new CartLine("B", 1)), NOW);
        assertThat(cart.lines()).containsExactly(new CartLine("A", 3), new CartLine("B", 1));
    }
}

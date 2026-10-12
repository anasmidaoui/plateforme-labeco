package ma.labeco.order.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OrderStatusTest {

    @Test
    void suitLeParcoursNominalEtapeParEtape() {
        assertThat(OrderStatus.EN_ATTENTE.canTransitionTo(OrderStatus.VALIDEE)).isTrue();
        assertThat(OrderStatus.VALIDEE.canTransitionTo(OrderStatus.EN_PREPARATION)).isTrue();
        assertThat(OrderStatus.EN_PREPARATION.canTransitionTo(OrderStatus.EXPEDIEE)).isTrue();
        assertThat(OrderStatus.EXPEDIEE.canTransitionTo(OrderStatus.LIVREE)).isTrue();
    }

    @Test
    void interditDeSauterOuDeRevenirSurUneEtape() {
        assertThat(OrderStatus.EN_ATTENTE.canTransitionTo(OrderStatus.EXPEDIEE)).isFalse();
        assertThat(OrderStatus.EXPEDIEE.canTransitionTo(OrderStatus.VALIDEE)).isFalse();
        assertThat(OrderStatus.VALIDEE.canTransitionTo(OrderStatus.VALIDEE)).isFalse();
    }

    @Test
    void annulationPossibleJusquALaLivraison() {
        assertThat(OrderStatus.EN_ATTENTE.canTransitionTo(OrderStatus.ANNULEE)).isTrue();
        assertThat(OrderStatus.EXPEDIEE.canTransitionTo(OrderStatus.ANNULEE)).isTrue();
        assertThat(OrderStatus.LIVREE.canTransitionTo(OrderStatus.ANNULEE)).isFalse();
    }

    @Test
    void uneCommandeTermineeNeBougePlus() {
        assertThat(OrderStatus.ANNULEE.canTransitionTo(OrderStatus.EN_ATTENTE)).isFalse();
        assertThat(OrderStatus.LIVREE.isFinal()).isTrue();
    }

    @Test
    void lesCodesCorrespondentAuTypePostgres() {
        assertThat(OrderStatus.fromCode("en-preparation")).contains(OrderStatus.EN_PREPARATION);
        assertThat(OrderStatus.fromCode("inconnu")).isEmpty();
    }
}

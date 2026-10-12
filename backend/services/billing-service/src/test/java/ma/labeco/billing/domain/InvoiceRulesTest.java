package ma.labeco.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import ma.labeco.billing.domain.InvoiceRules.Totals;
import ma.labeco.common.core.BusinessException;
import org.junit.jupiter.api.Test;

class InvoiceRulesTest {

    private static BigDecimal dh(String amount) {
        return new BigDecimal(amount);
    }

    @Test
    void numeroteParAnneeSurCinqChiffres() {
        assertThat(InvoiceRules.number(2026, 42)).isEqualTo("FAC-2026-00042");
    }

    @Test
    void neFactureQueCeQuiEstParti() {
        assertThatCode(() -> InvoiceRules.requireInvoiceable("CMD-2026-0431", "expediee")).doesNotThrowAnyException();
        assertThatCode(() -> InvoiceRules.requireInvoiceable("CMD-2026-0425", "livree")).doesNotThrowAnyException();
        for (String status : List.of("en-attente", "validee", "en-preparation", "annulee")) {
            assertThatThrownBy(() -> InvoiceRules.requireInvoiceable("CMD-2026-0428", status))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("CMD-2026-0428");
        }
    }

    @Test
    void accepteUneCommandeAvecRemiseEtPort() {
        // 10 × 95 (palier) au lieu de 10 × 100 : 1 000 brut, 50 de remise, 180 de port.
        Totals totals = new Totals(dh("1000.00"), dh("50.00"), dh("180.00"), dh("1130.00"), dh("226.00"), dh("1356.00"));
        assertThatCode(() -> InvoiceRules.requireConsistent("CMD-2026-0600", totals, List.of(dh("950.00"))))
                .doesNotThrowAnyException();
    }

    @Test
    void accepteLesCommandesDeDemonstration() {
        // Totaux recalcules depuis les lignes par db/demo d'order-service : ni remise ni port.
        Totals totals = new Totals(dh("5836.80"), dh("0"), dh("0"), dh("5836.80"), dh("1167.36"), dh("7004.16"));
        assertThatCode(() -> InvoiceRules.requireConsistent("CMD-2026-0431", totals,
                List.of(dh("2419.20"), dh("3417.60")))).doesNotThrowAnyException();
    }

    @Test
    void refuseDesTotauxQuiNeConcordentPas() {
        Totals wrongVat = new Totals(dh("1000.00"), dh("0"), dh("0"), dh("1000.00"), dh("100.00"), dh("1200.00"));
        assertThatThrownBy(() -> InvoiceRules.requireConsistent("CMD-X", wrongVat, List.of(dh("1000.00"))))
                .isInstanceOf(BusinessException.class);

        Totals missingLine = new Totals(dh("1000.00"), dh("0"), dh("0"), dh("1000.00"), dh("200.00"), dh("1200.00"));
        assertThatThrownBy(() -> InvoiceRules.requireConsistent("CMD-X", missingLine, List.of(dh("600.00"))))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> InvoiceRules.requireConsistent("CMD-X", missingLine, List.of()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void lEcheanceSuitLeModeDeReglement() {
        LocalDate issued = LocalDate.of(2026, 10, 9);
        assertThat(PaymentTerms.dueDate("compte-30j", issued)).isEqualTo(LocalDate.of(2026, 11, 8));
        assertThat(PaymentTerms.dueDate("bon-de-commande", issued)).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(PaymentTerms.dueDate("virement", issued)).isEqualTo(issued);
        assertThat(PaymentTerms.dueDate("carte", issued)).isEqualTo(issued);
        assertThatThrownBy(() -> PaymentTerms.dueDate("especes", issued)).isInstanceOf(BusinessException.class);
    }

    @Test
    void uneFactureOuverteSeRegleOuSAnnuleEtNeBougePlusEnsuite() {
        assertThat(InvoiceStatus.EMISE.canTransitionTo(InvoiceStatus.PAYEE)).isTrue();
        assertThat(InvoiceStatus.EN_RETARD.canTransitionTo(InvoiceStatus.PAYEE)).isTrue();
        assertThat(InvoiceStatus.EMISE.canTransitionTo(InvoiceStatus.ANNULEE)).isTrue();
        assertThat(InvoiceStatus.EMISE.canTransitionTo(InvoiceStatus.EN_RETARD)).isFalse();
        assertThat(InvoiceStatus.PAYEE.canTransitionTo(InvoiceStatus.ANNULEE)).isFalse();
        assertThat(InvoiceStatus.ANNULEE.canTransitionTo(InvoiceStatus.PAYEE)).isFalse();
    }
}

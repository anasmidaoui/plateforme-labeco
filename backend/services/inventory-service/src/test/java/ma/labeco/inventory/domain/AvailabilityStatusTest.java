package ma.labeco.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AvailabilityStatusTest {

    @Test
    void leDelaiMoyenRemplaceLaRuptureEtLeSurCommande() {
        assertThat(AvailabilityStatus.of(0, 5, false, 5)).isEqualTo("average-delay");
        assertThat(AvailabilityStatus.of(0, 5, true, 5)).isEqualTo("average-delay");
        assertThat(AvailabilityStatus.averageDelayLabel(5)).isEqualTo("5 j");
    }

    @Test
    void leStockDisponiblePasseAvantLeDelaiMoyen() {
        assertThat(AvailabilityStatus.of(30, 5, false, 5)).isEqualTo("in-stock");
        assertThat(AvailabilityStatus.of(2, 5, false, 5)).isEqualTo("low-stock");
    }

    @Test
    @DisplayName("stock confortable au-dessus du seuil")
    void inStock() {
        assertThat(AvailabilityStatus.of(103, 5, false)).isEqualTo("in-stock");
    }

    @Test
    @DisplayName("le seuil bas est inclusif : pile au seuil, on alerte deja")
    void thresholdIsInclusive() {
        assertThat(AvailabilityStatus.of(5, 5, false)).isEqualTo("low-stock");
        assertThat(AvailabilityStatus.of(6, 5, false)).isEqualTo("in-stock");
    }

    @Test
    @DisplayName("une seule unite reste un stock limite, pas une rupture")
    void oneUnitIsLowNotOut() {
        assertThat(AvailabilityStatus.of(1, 5, false)).isEqualTo("low-stock");
    }

    @Test
    @DisplayName("zero sans reapprovisionnement date : rupture")
    void outOfStock() {
        assertThat(AvailabilityStatus.of(0, 5, false)).isEqualTo("out-of-stock");
    }

    @Test
    @DisplayName("zero avec reapprovisionnement date : sur commande, donc vendable")
    void onOrder() {
        assertThat(AvailabilityStatus.of(0, 5, true)).isEqualTo("on-order");
    }

    @Test
    @DisplayName("une quantite negative ne doit jamais passer pour disponible")
    void negativeIsNeverAvailable() {
        assertThat(AvailabilityStatus.of(-3, 5, false)).isEqualTo("out-of-stock");
        assertThat(AvailabilityStatus.of(-3, 5, true)).isEqualTo("on-order");
    }

    @Test
    @DisplayName("un seuil a zero : toute quantite positive est un stock normal")
    void zeroThreshold() {
        assertThat(AvailabilityStatus.of(1, 0, false)).isEqualTo("in-stock");
    }
}

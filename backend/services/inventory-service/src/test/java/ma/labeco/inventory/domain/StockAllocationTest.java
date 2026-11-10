package ma.labeco.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import ma.labeco.inventory.domain.StockAllocation.Shelf;
import ma.labeco.inventory.domain.StockAllocation.Take;
import org.junit.jupiter.api.Test;

class StockAllocationTest {

    private static final Shelf RABAT = new Shelf(1, 10, 2, false);   // 8 disponibles
    private static final Shelf FES = new Shelf(2, 3, 0, false);      // 3 disponibles

    @Test
    void uneReferenceADelaiMoyenSeCommandeSansStock() {
        assertThat(StockAllocation.forOrder(42, List.of(), 4, true)).isEmpty();
        assertThat(StockAllocation.forOrder(42, List.of(FES), 5, true))
                .containsExactly(new Take(2, 3));
        assertThatThrownBy(() -> StockAllocation.forOrder(42, List.of(FES), 5, false))
                .isInstanceOf(InsufficientStock.class);
    }

    @Test
    void unSeulDepotQuandIlSuffit() {
        assertThat(StockAllocation.forOrder(42, List.of(FES, RABAT), 5))
                .containsExactly(new Take(1, 5));
    }

    @Test
    void completeAvecUnSecondDepot() {
        assertThat(StockAllocation.forOrder(42, List.of(RABAT, FES), 10))
                .containsExactly(new Take(1, 8), new Take(2, 2));
    }

    @Test
    void refuseCeQuiDepasseLeStockSansReapprovisionnement() {
        assertThatThrownBy(() -> StockAllocation.forOrder(42, List.of(RABAT, FES), 12))
                .isInstanceOfSatisfying(InsufficientStock.class, e -> {
                    assertThat(e.variantId()).isEqualTo(42);
                    assertThat(e.available()).isEqualTo(11);
                    assertThat(e.requested()).isEqualTo(12);
                });
    }

    @Test
    void uneReferenceSansStockEstEnRupture() {
        assertThatThrownBy(() -> StockAllocation.forOrder(42, List.of(), 1))
                .isInstanceOf(InsufficientStock.class);
    }

    @Test
    void surCommandeOnReserveCeQuiExisteEtOnAccepteLeReste() {
        Shelf restock = new Shelf(3, 0, 0, true);
        assertThat(StockAllocation.forOrder(42, List.of(FES, restock), 5))
                .containsExactly(new Take(2, 3));
        assertThat(StockAllocation.forOrder(42, List.of(restock), 5)).isEmpty();
    }

    @Test
    void lExpeditionExigeCeQuiManquait() {
        assertThat(StockAllocation.forShipment(42, List.of(FES), 0)).isEmpty();
        assertThat(StockAllocation.forShipment(42, List.of(FES), 2)).containsExactly(new Take(2, 2));
        // Même avec un réapprovisionnement prévu : on n'expédie pas ce qu'on n'a pas.
        assertThatThrownBy(() -> StockAllocation.forShipment(42, List.of(new Shelf(3, 1, 0, true)), 2))
                .isInstanceOf(InsufficientStock.class);
    }
}

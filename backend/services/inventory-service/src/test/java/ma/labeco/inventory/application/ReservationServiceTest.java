package ma.labeco.inventory.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import ma.labeco.common.core.BusinessException;
import ma.labeco.inventory.application.ReservationService.StockLine;
import ma.labeco.inventory.domain.InsufficientStock;
import ma.labeco.inventory.domain.StockAllocation.Shelf;
import ma.labeco.inventory.infrastructure.ReservationRepository;
import ma.labeco.inventory.infrastructure.ReservationRepository.OpenReservation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReservationServiceTest {

    private static final long ORDER = 500;
    private static final long GLOVES = 11;
    private static final long PIPETTES = 12;

    private ReservationRepository repo;
    private ReservationService service;

    @BeforeEach
    void setUp() {
        repo = mock(ReservationRepository.class);
        service = new ReservationService(repo);
    }

    @Test
    void reserveChaqueReferenceAdditionneeSurDeuxLignes() {
        when(repo.lockShelves(Set.of(GLOVES))).thenReturn(Map.of(GLOVES, List.of(new Shelf(1, 10, 0, false))));

        service.reserve(ORDER, List.of(new StockLine(GLOVES, 2), new StockLine(GLOVES, 3)));

        verify(repo).reserve(ORDER, GLOVES, 1, 5);
    }

    @Test
    void toutOuRienUneLigneEnRuptureEtRienNEstReserve() {
        when(repo.lockShelves(Set.of(GLOVES, PIPETTES))).thenReturn(Map.of(
                GLOVES, List.of(new Shelf(1, 10, 0, false)),
                PIPETTES, List.of(new Shelf(1, 1, 0, false))));

        assertThatThrownBy(() -> service.reserve(ORDER,
                List.of(new StockLine(GLOVES, 2), new StockLine(PIPETTES, 4))))
                .isInstanceOf(InsufficientStock.class);
        verify(repo, never()).reserve(anyLong(), anyLong(), anyLong(), anyInt());
    }

    @Test
    void uneCommandeDejaReserveeNeReservePasDeuxFois() {
        when(repo.hasAny(ORDER)).thenReturn(true);

        service.reserve(ORDER, List.of(new StockLine(GLOVES, 2)));

        verify(repo, never()).lockShelves(Set.of(GLOVES));
        verify(repo, never()).reserve(anyLong(), anyLong(), anyLong(), anyInt());
    }

    @Test
    void lAnnulationLibereLesReservationsOuvertes() {
        OpenReservation open = new OpenReservation(1, GLOVES, 1, 5);
        when(repo.lockOpen(ORDER)).thenReturn(List.of(open));

        service.release(ORDER);

        verify(repo).release(open);
    }

    @Test
    void lExpeditionRetireLeReserveEtPreleveCeQuiManquait() {
        OpenReservation open = new OpenReservation(1, GLOVES, 1, 3);
        when(repo.lockOpen(ORDER)).thenReturn(List.of(open));
        when(repo.lockShelves(Set.of(GLOVES))).thenReturn(Map.of(GLOVES, List.of(new Shelf(1, 10, 3, false))));

        service.ship(ORDER, List.of(new StockLine(GLOVES, 5)));

        verify(repo).ship(open);
        verify(repo).shipUnreserved(ORDER, GLOVES, 1, 2);
    }

    @Test
    void lExpeditionEstRefuseeSiLeResteNEstPasEnStock() {
        OpenReservation open = new OpenReservation(1, GLOVES, 1, 3);
        when(repo.lockOpen(ORDER)).thenReturn(List.of(open));
        when(repo.lockShelves(Set.of(GLOVES))).thenReturn(Map.of(GLOVES, List.of(new Shelf(1, 3, 3, true))));

        assertThatThrownBy(() -> service.ship(ORDER, List.of(new StockLine(GLOVES, 5))))
                .isInstanceOf(InsufficientStock.class);
        verify(repo, never()).ship(open);
    }

    @Test
    void uneCommandeDejaExpedieeNEstPasRetireeDeuxFois() {
        when(repo.shipped(ORDER)).thenReturn(true);

        service.ship(ORDER, List.of(new StockLine(GLOVES, 5)));

        verify(repo, never()).lockOpen(ORDER);
    }

    @Test
    void refuseUneLigneInvalide() {
        assertThatThrownBy(() -> service.reserve(ORDER, List.of(new StockLine(GLOVES, 0))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.reserve(ORDER, List.of()))
                .isInstanceOf(BusinessException.class);
    }
}

package ma.labeco.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.Caller;
import ma.labeco.order.api.dto.OrderDtos.CreateOrder;
import ma.labeco.order.api.dto.OrderDtos.CreateOrderLine;
import ma.labeco.order.api.dto.OrderDtos.Order;
import ma.labeco.order.application.port.CatalogPort.PricedVariant;
import ma.labeco.order.application.port.CatalogPort;
import ma.labeco.order.application.port.InventoryPort.ShortStock;
import ma.labeco.order.application.port.InventoryPort.StockLine;
import ma.labeco.order.application.port.InventoryPort;
import ma.labeco.order.domain.OrderStatus;
import ma.labeco.order.infrastructure.OrderRepository.StockedLine;
import ma.labeco.order.infrastructure.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Le stock suit la commande : réservé à la commande, retiré à l'expédition, rendu à l'annulation. */
class OrderStockTest {

    private static final Caller CLIENT = new Caller(false, 1L);
    private static final PricedVariant GLOVES = new PricedVariant("112-4193", "4193", "Gants en nitrile",
            new BigDecimal("100.00"), List.of());

    private OrderRepository orders;
    private CatalogPort catalog;
    private InventoryPort inventory;
    private OrderService service;

    @BeforeEach
    void setUp() {
        orders = mock(OrderRepository.class);
        catalog = mock(CatalogPort.class);
        inventory = mock(InventoryPort.class);
        service = new OrderService(orders, catalog, inventory);
        when(orders.nextReference(anyInt())).thenReturn("CMD-2026-0600");
        when(orders.insert(any())).thenReturn(99L);
        when(orders.findById(99L)).thenReturn(Optional.of(new Order("99", "CMD-2026-0600", "2026-10-06", "Test",
                "Laboratoire Al Madina Analyses", "en-attente", List.of(), BigDecimal.ONE, BigDecimal.ONE,
                "virement", "", null, null)));
        when(catalog.pricedVariants(List.of("112-4193"))).thenReturn(List.of(GLOVES));
    }

    private static CreateOrder order(int quantity) {
        return new CreateOrder("Salma El Amrani", null, "12, rue Ibn Battouta", "Casablanca", "20330", null, null,
                "virement", "Laboratoire Al Madina Analyses", null, "12, rue Ibn Battouta", "Casablanca",
                List.of(new CreateOrderLine("112-4193", "Gants", quantity, new BigDecimal("100.00"))));
    }

    @Test
    void laCommandeReserveSonStockEtEnregistreLaVariante() {
        service.place(order(3), CLIENT);

        verify(inventory).reserve(99L, List.of(new StockLine(4193, 3)));
    }

    @Test
    void unStockInsuffisantRefuseLaCommandeAvecLeNomDuProduit() {
        doThrow(new ShortStock(4193, 2, 3)).when(inventory).reserve(eq(99L), anyList());

        assertThatThrownBy(() -> service.place(order(3), CLIENT))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("OUT_OF_STOCK");
                    assertThat(e.getMessage()).contains("« Gants en nitrile »", "2 disponible(s)", "vous en demandez 3");
                });
    }

    @Test
    void lExpeditionRetireLaCommandeDuStock() {
        when(orders.statusOf(99L)).thenReturn(Optional.of(OrderStatus.EN_PREPARATION));
        when(orders.updateStatus(99L, OrderStatus.EN_PREPARATION, OrderStatus.EXPEDIEE, null, null)).thenReturn(true);
        when(orders.stockedLines(99L)).thenReturn(List.of(new StockedLine("112-4193", "Gants en nitrile", 4193L, 3)));

        service.changeStatus(99L, "expediee", null);

        verify(inventory).ship(99L, List.of(new StockLine(4193, 3)));
    }

    @Test
    void uneCommandeAncienneRetrouveSaVarianteParLaReference() {
        when(orders.statusOf(99L)).thenReturn(Optional.of(OrderStatus.EN_PREPARATION));
        when(orders.updateStatus(99L, OrderStatus.EN_PREPARATION, OrderStatus.EXPEDIEE, null, null)).thenReturn(true);
        when(orders.stockedLines(99L)).thenReturn(List.of(new StockedLine("112-4193", "Gants en nitrile", null, 3)));

        service.changeStatus(99L, "expediee", null);

        verify(inventory).ship(99L, List.of(new StockLine(4193, 3)));
    }

    @Test
    void onNExpediePasCeQuiNEstPasEnStock() {
        when(orders.statusOf(99L)).thenReturn(Optional.of(OrderStatus.EN_PREPARATION));
        when(orders.updateStatus(99L, OrderStatus.EN_PREPARATION, OrderStatus.EXPEDIEE, null, null)).thenReturn(true);
        when(orders.stockedLines(99L)).thenReturn(List.of(new StockedLine("112-4193", "Gants en nitrile", 4193L, 3)));
        doThrow(new ShortStock(4193, 1, 3)).when(inventory).ship(eq(99L), anyList());

        assertThatThrownBy(() -> service.changeStatus(99L, "expediee", null))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("STOCK_TOO_LOW");
                    assertThat(e.getMessage()).contains("il manque 2 « Gants en nitrile »");
                });
    }

    @Test
    void lAnnulationRendLeStockReserve() {
        when(orders.statusOf(99L)).thenReturn(Optional.of(OrderStatus.VALIDEE));
        when(orders.updateStatus(99L, OrderStatus.VALIDEE, OrderStatus.ANNULEE, "client", null)).thenReturn(true);

        service.changeStatus(99L, "annulee", "client");

        verify(inventory).release(99L);
    }

    @Test
    void lesAutresEtapesNeTouchentPasAuStock() {
        when(orders.statusOf(99L)).thenReturn(Optional.of(OrderStatus.EN_ATTENTE));
        when(orders.updateStatus(99L, OrderStatus.EN_ATTENTE, OrderStatus.VALIDEE, null, null)).thenReturn(true);

        service.changeStatus(99L, "validee", null);

        verify(inventory, never()).ship(anyLong(), anyList());
        verify(inventory, never()).release(anyLong());
        verify(orders, never()).stockedLines(anyLong());
        verify(catalog, never()).pricedVariants(anyList());
    }

    @org.junit.jupiter.api.Test
    void lAuteurDUnChangementDeStatutPartALHistorique() {
        when(orders.statusOf(99L)).thenReturn(java.util.Optional.of(OrderStatus.EN_ATTENTE));
        when(orders.updateStatus(99L, OrderStatus.EN_ATTENTE, OrderStatus.VALIDEE, null, "admin@labeco.ma"))
                .thenReturn(true);

        service.changeStatus(99L, "validee", null, "admin@labeco.ma");

        org.mockito.Mockito.verify(orders)
                .updateStatus(99L, OrderStatus.EN_ATTENTE, OrderStatus.VALIDEE, null, "admin@labeco.ma");
    }
}

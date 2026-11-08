package ma.labeco.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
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
import ma.labeco.order.application.port.InventoryPort;
import ma.labeco.order.domain.LinePricing.Tier;
import ma.labeco.order.infrastructure.OrderRepository.NewOrder;
import ma.labeco.order.infrastructure.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Le prix d'une commande vient du catalogue, pas du navigateur. */
class OrderPricingTest {

    private static final Caller CLIENT = new Caller(false, 1L);
    private static final PricedVariant GLOVES = new PricedVariant("112-4193", "4193", "Gants en nitrile",
            new BigDecimal("100.00"),
            List.of(new Tier(1, new BigDecimal("100.00")), new Tier(10, new BigDecimal("95.00"))));

    private OrderRepository orders;
    private CatalogPort catalog;
    private OrderService service;

    @BeforeEach
    void setUp() {
        orders = mock(OrderRepository.class);
        catalog = mock(CatalogPort.class);
        service = new OrderService(orders, catalog, mock(InventoryPort.class));
        when(orders.nextReference(anyInt())).thenReturn("CMD-2026-0600");
        when(orders.insert(any())).thenReturn(99L);
        when(orders.findById(99L)).thenReturn(Optional.of(new Order("99", "CMD-2026-0600", "2026-10-06", "Test",
                "Laboratoire Al Madina Analyses", "en-attente", List.of(), BigDecimal.ONE, BigDecimal.ONE,
                "virement", "", null, null)));
    }

    private static CreateOrder order(String ref, int quantity, String unitPrice) {
        return new CreateOrder("Salma El Amrani", null, "12, rue Ibn Battouta", "Casablanca", "20330", null, null,
                "virement", "Laboratoire Al Madina Analyses", null, "12, rue Ibn Battouta", "Casablanca",
                List.of(new CreateOrderLine(ref, "nom saisi par le navigateur", quantity, new BigDecimal(unitPrice))));
    }

    private String codeOf(Runnable call) {
        try {
            call.run();
        } catch (BusinessException e) {
            return e.getCode();
        }
        throw new AssertionError("une BusinessException etait attendue");
    }

    @Test
    void enregistreLePrixDuPalierEtLaRemiseDeVolumeCalculesParLeServeur() {
        when(catalog.pricedVariants(List.of("112-4193"))).thenReturn(List.of(GLOVES));

        service.place(order("112-4193", 10, "95.00"), CLIENT);

        ArgumentCaptor<NewOrder> saved = ArgumentCaptor.forClass(NewOrder.class);
        verify(orders).insert(saved.capture());
        assertThat(saved.getValue().organizationId()).isEqualTo(1L);
        assertThat(saved.getValue().lines().get(0).unitPriceHt()).isEqualByComparingTo("95.00");
        // Le nom vient du catalogue, pas de ce que le navigateur a envoye.
        assertThat(saved.getValue().lines().get(0).name()).isEqualTo("Gants en nitrile");
        assertThat(saved.getValue().totals().subtotalHt().amount()).isEqualByComparingTo("1000.00");
        assertThat(saved.getValue().totals().volumeDiscount().amount()).isEqualByComparingTo("50.00");
    }

    @Test
    void refuseUnPrixModifieDansLeNavigateurSansRienEnregistrer() {
        when(catalog.pricedVariants(anyList())).thenReturn(List.of(GLOVES));

        assertThatThrownBy(() -> service.place(order("112-4193", 10, "0.01"), CLIENT))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("95,00 DH HT, et non 0,01");
        verify(orders, never()).insert(any());
    }

    @Test
    void refuseUneReferenceQuiNExistePlus() {
        when(catalog.pricedVariants(anyList())).thenReturn(List.of());

        assertThat(codeOf(() -> service.place(order("RETIREE-1", 1, "10.00"), CLIENT))).isEqualTo("UNKNOWN_REFERENCE");
        verify(orders, never()).insert(any());
    }

    @Test
    void refuseQuandLeTarifNAPasPuEtreVerifie() {
        when(catalog.pricedVariants(anyList()))
                .thenReturn(List.of(new PricedVariant("112-4193", "4193", "Gants en nitrile", null, List.of())));

        assertThat(codeOf(() -> service.place(order("112-4193", 1, "100.00"), CLIENT))).isEqualTo("PRICE_UNAVAILABLE");
        verify(orders, never()).insert(any());
    }
}

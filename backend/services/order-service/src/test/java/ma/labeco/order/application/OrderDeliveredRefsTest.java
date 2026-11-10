package ma.labeco.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import ma.labeco.common.security.Caller;
import ma.labeco.order.application.port.CatalogPort;
import ma.labeco.order.application.port.InventoryPort;
import ma.labeco.order.infrastructure.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Ce que catalog-service apprend avant d'accepter un avis : les références reçues. */
class OrderDeliveredRefsTest {

    private OrderRepository orders;
    private OrderService service;

    @BeforeEach
    void setUp() {
        orders = mock(OrderRepository.class);
        service = new OrderService(orders, mock(CatalogPort.class), mock(InventoryPort.class));
    }

    @Test
    void leLaboratoireDuJetonEstSeulInterroge() {
        when(orders.deliveredRefs(7L, List.of("ACN-1", "ACN-2"))).thenReturn(List.of("ACN-2"));

        assertThat(service.deliveredRefs(new Caller(false, 7L), Arrays.asList(" ACN-1 ", "ACN-2", "", null, "ACN-1")))
                .containsExactly("ACN-2");
    }

    @Test
    void lAdministrationNaRienRecu() {
        assertThat(service.deliveredRefs(new Caller(true, null), List.of("ACN-1"))).isEmpty();
        assertThat(service.deliveredRefs(new Caller(false, 7L), null)).isEmpty();
        verify(orders, never()).deliveredRefs(anyLong(), anyCollection());
    }
}

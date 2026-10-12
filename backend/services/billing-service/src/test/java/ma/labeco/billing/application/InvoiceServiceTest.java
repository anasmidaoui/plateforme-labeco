package ma.labeco.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import ma.labeco.billing.api.dto.InvoiceDtos.Invoice;
import ma.labeco.billing.application.port.OrderPort;
import ma.labeco.billing.application.port.OrderPort.Line;
import ma.labeco.billing.application.port.OrderPort.OrderToInvoice;
import ma.labeco.billing.domain.InvoiceStatus;
import ma.labeco.billing.infrastructure.InvoiceRepository;
import ma.labeco.billing.infrastructure.InvoiceRepository.NewInvoice;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.Caller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class InvoiceServiceTest {

    /** Midi a Casablanca le 9 octobre 2026. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-09T11:00:00Z"), ZoneOffset.UTC);

    private InvoiceRepository invoices;
    private OrderPort orders;
    private InvoiceService service;

    private static OrderToInvoice order(String status) {
        return new OrderToInvoice(7L, "CMD-2026-0600", 1L, status, "compte-30j", "BC-889",
                "Laboratoire Al Madina Analyses", "001234567000089", "12, rue Ibn Battouta", "Casablanca",
                new BigDecimal("1000.00"), new BigDecimal("50.00"), new BigDecimal("180.00"),
                new BigDecimal("1130.00"), new BigDecimal("226.00"), new BigDecimal("1356.00"),
                List.of(new Line("112-4193", "Gants en nitrile", 10, new BigDecimal("95.00"),
                        new BigDecimal("0.2000"), new BigDecimal("950.00"))));
    }

    private static String codeOf(Runnable call) {
        try {
            call.run();
        } catch (BusinessException e) {
            return e.getCode();
        }
        throw new AssertionError("une BusinessException etait attendue");
    }

    @BeforeEach
    void setUp() {
        invoices = mock(InvoiceRepository.class);
        orders = mock(OrderPort.class);
        service = new InvoiceService(invoices, orders, CLOCK);
        when(invoices.nextNumber(anyInt())).thenReturn(12);
        when(invoices.insert(any())).thenReturn(99L);
        when(invoices.findById(eq(99L), any())).thenReturn(Optional.of(new Invoice("99", "FAC-2026-00012", "7",
                "CMD-2026-0600", "emise", "2026-10-09", "2026-11-08", null, "compte-30j", null, "BC-889",
                "Laboratoire Al Madina Analyses", null, "", "", BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, null, List.of())));
    }

    @Test
    void emetLaFactureDUneCommandeExpedieeEnRecopiantTout() {
        when(orders.orderToInvoice(7L, "jeton-admin")).thenReturn(order("expediee"));

        service.issue(7L, "jeton-admin");

        ArgumentCaptor<NewInvoice> saved = ArgumentCaptor.forClass(NewInvoice.class);
        verify(invoices).insert(saved.capture());
        NewInvoice invoice = saved.getValue();
        assertThat(invoice.number()).isEqualTo("FAC-2026-00012");
        assertThat(invoice.organizationId()).isEqualTo(1L);
        assertThat(invoice.issuedAt()).isEqualTo(LocalDate.of(2026, 10, 9));
        assertThat(invoice.dueAt()).isEqualTo(LocalDate.of(2026, 11, 8));
        assertThat(invoice.billingIce()).isEqualTo("001234567000089");
        assertThat(invoice.totalTtc()).isEqualByComparingTo("1356.00");
        assertThat(invoice.lines()).singleElement()
                .satisfies(line -> assertThat(line.unitPriceHt()).isEqualByComparingTo("95.00"));
    }

    @Test
    void refuseUneCommandeQuiNEstPasPartie() {
        when(orders.orderToInvoice(anyLong(), any())).thenReturn(order("en-preparation"));

        assertThat(codeOf(() -> service.issue(7L, "jeton-admin"))).isEqualTo("ORDER_NOT_INVOICEABLE");
        verify(invoices, never()).nextNumber(anyInt());
        verify(invoices, never()).insert(any());
    }

    @Test
    void refuseDeFacturerDeuxFoisLaMemeCommande() {
        when(orders.orderToInvoice(anyLong(), any())).thenReturn(order("livree"));
        when(invoices.activeInvoiceNumber(7L)).thenReturn(Optional.of("FAC-2026-00003"));

        assertThat(codeOf(() -> service.issue(7L, "jeton-admin"))).isEqualTo("ALREADY_INVOICED");
        // Aucun numero consomme : la numerotation reste continue.
        verify(invoices, never()).nextNumber(anyInt());
    }

    @Test
    void unClientNeVoitQueLesFacturesDeSonLaboratoire() {
        service.list(new Caller(false, 4L));
        verify(invoices).findByOrganization(eq(4L), any());
        verify(invoices, never()).findAll(any());

        when(invoices.findByIdForOrganization(eq(99L), eq(4L), any())).thenReturn(Optional.empty());
        assertThat(codeOf(() -> service.get(99L, new Caller(false, 4L)))).isEqualTo("INVOICE_NOT_FOUND");
    }

    @Test
    void lAnnulationExigeUnMotif() {
        when(invoices.storedStatus(99L)).thenReturn(Optional.of(InvoiceStatus.EMISE));

        assertThat(codeOf(() -> service.close(99L, "annulee", "  "))).isEqualTo("REASON_REQUIRED");
        verify(invoices, never()).close(anyLong(), any(), any());
    }

    @Test
    void uneFactureRegleeNeSAnnulePas() {
        when(invoices.storedStatus(99L)).thenReturn(Optional.of(InvoiceStatus.PAYEE));

        assertThat(codeOf(() -> service.close(99L, "annulee", "erreur de saisie"))).isEqualTo("INVALID_TRANSITION");
    }

    @Test
    void enregistreUnReglementAvecSaReference() {
        when(invoices.storedStatus(99L)).thenReturn(Optional.of(InvoiceStatus.EMISE));
        when(invoices.close(99L, InvoiceStatus.PAYEE, "VIR-2026-1188")).thenReturn(true);

        service.close(99L, "payee", " VIR-2026-1188 ");

        verify(invoices).close(99L, InvoiceStatus.PAYEE, "VIR-2026-1188");
    }
}

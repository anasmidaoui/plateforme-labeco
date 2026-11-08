package ma.labeco.quote.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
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
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.Caller;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteLineRequest;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteRequest;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteUpdate;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteView;
import ma.labeco.quote.infrastructure.QuoteRepository;
import ma.labeco.quote.infrastructure.QuoteRepository.NewQuote;
import ma.labeco.quote.infrastructure.QuoteRepository.Pricing;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class QuoteServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-08T10:00:00Z");

    private QuoteRepository repository;
    private QuoteService service;

    @BeforeEach
    void setUp() {
        repository = mock(QuoteRepository.class);
        service = new QuoteService(repository, Clock.fixed(NOW, ZoneOffset.UTC));
        when(repository.nextReference(2026)).thenReturn("DEV-2026-0001");
        when(repository.find(anyLong(), any())).thenReturn(Optional.of(new QuoteView("9", "DEV-2026-0001",
                "2026-11-08", null, "brouillon", "Mikafarm", List.of(), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, "Anas", "anas@mikafarm.ma", null, null, null, null, null, null, null, false,
                NOW.toString(), null)));
    }

    private static QuoteRequest request(String website, List<QuoteLineRequest> lines, String comment) {
        return new QuoteRequest(" Mikafarm ", "", "Anas El Midaoui", " anas@mikafarm.ma ", "", null, "Oujda", null,
                "", comment, false, lines, website);
    }

    private static final List<QuoteLineRequest> ONE_LINE =
            List.of(new QuoteLineRequest("CHEM-ACN-025", "Acétonitrile HPLC 2,5 L", 6));

    @Test
    void uneDemandeDUnClientEstRattacheeASonLaboratoire() {
        when(repository.insert(any())).thenReturn(9L);

        service.submit(request(null, ONE_LINE, null), new Caller(false, 3L));

        ArgumentCaptor<NewQuote> saved = ArgumentCaptor.forClass(NewQuote.class);
        verify(repository).insert(saved.capture());
        assertThat(saved.getValue().organizationId()).isEqualTo(3L);
        assertThat(saved.getValue().company()).isEqualTo("Mikafarm");
        assertThat(saved.getValue().email()).isEqualTo("anas@mikafarm.ma");
        assertThat(saved.getValue().ice()).isNull();
    }

    @Test
    void uneDemandeDeVisiteurNAPasDeLaboratoire() {
        when(repository.insert(any())).thenReturn(9L);

        service.submit(request(null, ONE_LINE, null), null);

        ArgumentCaptor<NewQuote> saved = ArgumentCaptor.forClass(NewQuote.class);
        verify(repository).insert(saved.capture());
        assertThat(saved.getValue().organizationId()).isNull();
    }

    @Test
    void unRobotNEnregistreRien() {
        QuoteView view = service.submit(request("http://spam", ONE_LINE, null), null);

        assertThat(view.reference()).isEqualTo("DEV-2026-0000");
        verify(repository, never()).insert(any());
    }

    @Test
    void uneDemandeVideEstRefusee() {
        assertThatThrownBy(() -> service.submit(request(null, List.of(), " "), null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("EMPTY_QUOTE");
    }

    @Test
    void tropDeDemandesParHeureSontRefusees() {
        when(repository.countSince(eq("anas@mikafarm.ma"), any())).thenReturn(QuoteService.MAX_PER_WINDOW);

        assertThatThrownBy(() -> service.submit(request(null, ONE_LINE, null), null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("TOO_MANY_QUOTES");
    }

    @Test
    void laRemiseSAppliqueAvantLaTva() {
        Pricing pricing = QuoteService.price(new BigDecimal("10000"), new BigDecimal("5"));

        assertThat(pricing.discountHt()).isEqualByComparingTo("500.00");
        assertThat(pricing.totalHt()).isEqualByComparingTo("9500.00");
        assertThat(pricing.vat()).isEqualByComparingTo("1900.00");
        assertThat(pricing.totalTtc()).isEqualByComparingTo("11400.00");
    }

    @Test
    void envoyerUnDevisNonChiffreEstRefuse() {
        when(repository.subtotal(9L)).thenReturn(BigDecimal.ZERO);

        assertThatThrownBy(() -> service.update(9L, new QuoteUpdate("envoyee", null, null, null)))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("QUOTE_NOT_PRICED");
        verify(repository, never()).update(anyLong(), anyString(), any(), any(), anyBoolean());
    }

    @Test
    void envoyerUnDevisPoseSaValiditeATrenteJours() {
        when(repository.update(eq(9L), eq("envoyee"), any(), any(), eq(true))).thenReturn(true);

        service.update(9L, new QuoteUpdate("envoyee", new BigDecimal("12500"), BigDecimal.ZERO, null));

        verify(repository).update(eq(9L), eq("envoyee"), any(), eq(LocalDate.of(2026, 12, 8)), eq(true));
    }
}

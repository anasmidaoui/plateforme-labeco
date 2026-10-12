package ma.labeco.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.api.dto.ContactDtos.ContactMessage;
import ma.labeco.identity.api.dto.ContactDtos.ContactRequest;
import ma.labeco.identity.infrastructure.ContactRepository;
import ma.labeco.identity.infrastructure.ContactRepository.NewMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ContactServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-09T10:00:00Z");
    private static final ContactMessage SAVED = new ContactMessage("42", "MSG-2026-00042", "sav", "Salma El Amrani",
            "salma@almadina.ma", null, "Laboratoire Al Madina", null, "Étalonnage de la centrifugeuse",
            "2026-10-09 11:00", null, null);

    private ContactRepository messages;
    private ContactMailer mailer;
    private ContactService service;

    private static ContactRequest request(String website) {
        return new ContactRequest("sav", " Salma El Amrani ", " salma@almadina.ma ", " ", "Laboratoire Al Madina",
                null, "Étalonnage de la centrifugeuse", website);
    }

    @BeforeEach
    void setUp() {
        messages = mock(ContactRepository.class);
        mailer = mock(ContactMailer.class);
        // Executor synchrone : la tache de fond s'execute dans le test.
        service = new ContactService(messages, mailer, Runnable::run, Clock.fixed(NOW, ZoneOffset.UTC));
        when(messages.insert(any())).thenReturn(42L);
        when(messages.findById(42L)).thenReturn(Optional.of(SAVED));
    }

    @Test
    void enregistreLeMessagePuisLeTransmetAuServiceClient() {
        assertThat(service.submit(request(null)).reference()).isEqualTo("MSG-2026-00042");

        ArgumentCaptor<NewMessage> saved = ArgumentCaptor.forClass(NewMessage.class);
        verify(messages).insert(saved.capture());
        assertThat(saved.getValue().name()).isEqualTo("Salma El Amrani");
        assertThat(saved.getValue().email()).isEqualTo("salma@almadina.ma");
        assertThat(saved.getValue().phone()).isNull();
        verify(mailer).forwardToSupport(SAVED, "SAV, étalonnage et qualification");
    }

    @Test
    void unRobotQuiRemplitLeChampPiegeNEnregistreRien() {
        assertThat(service.submit(request("https://spam.example")).reference()).startsWith("MSG-2026-");
        verify(messages, never()).insert(any());
        verify(mailer, never()).forwardToSupport(any(), anyString());
    }

    @Test
    void limiteLeNombreDeMessagesParAdresse() {
        when(messages.countSince(eq("salma@almadina.ma"), eq(NOW.minus(ContactService.WINDOW))))
                .thenReturn(ContactService.MAX_PER_WINDOW);

        assertThatThrownBy(() -> service.submit(request(null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("patienter");
        verify(messages, never()).insert(any());
    }

    @Test
    void unePanneSmtpNeFaitPasEchouerLEnvoi() {
        doThrow(new IllegalStateException("SMTP injoignable")).when(mailer).forwardToSupport(any(), anyString());

        assertThat(service.submit(request(null)).reference()).isEqualTo("MSG-2026-00042");
        verify(messages).insert(any());
    }

    @Test
    void chaqueObjetDuFormulaireAUnLibelle() {
        assertThat(ContactService.SUBJECTS).containsOnlyKeys("commercial", "commande", "sav", "catalogue", "compte",
                "autre");
    }
}

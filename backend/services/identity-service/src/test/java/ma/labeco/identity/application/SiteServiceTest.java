package ma.labeco.identity.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.api.dto.SiteDtos.SiteRequest;
import ma.labeco.identity.api.dto.SiteDtos.SiteView;
import ma.labeco.identity.application.CurrentClient.Client;
import ma.labeco.identity.infrastructure.SiteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SiteServiceTest {

    private static final String SUBJECT = "7a1c5e0e-2b8f-4c61-9d0a-3f5b2c8e1d47";
    private static final long LAB = 3L;

    private SiteRepository sites;
    private SiteService service;

    @BeforeEach
    void setUp() {
        sites = mock(SiteRepository.class);
        CurrentClient current = mock(CurrentClient.class);
        when(current.of(SUBJECT)).thenReturn(new Client(42L, LAB));
        service = new SiteService(sites, current);
    }

    private static SiteRequest oujda() {
        return new SiteRequest("  Laboratoire central ", " ", "", " 5, rue Al Massira ", "Oujda", "60000");
    }

    private static SiteView site(long id, boolean main) {
        return new SiteView(String.valueOf(id), "Site " + id, null, null, "5, rue Al Massira", "Oujda", "60000", main);
    }

    @Test
    void lePremierSiteDevientLeSitePrincipalChampsNettoyes() {
        when(sites.countActive(LAB)).thenReturn(0);
        when(sites.create(eq(LAB), any(), eq(true))).thenReturn(9L);
        when(sites.find(LAB, 9L)).thenReturn(Optional.of(site(9, true)));

        service.create(SUBJECT, oujda());

        verify(sites).create(LAB, new SiteRequest("Laboratoire central", null, null, "5, rue Al Massira",
                "Oujda", "60000"), true);
    }

    @Test
    void unSiteDePlusNEstPasPrincipal() {
        when(sites.countActive(LAB)).thenReturn(2);
        when(sites.create(eq(LAB), any(), eq(false))).thenReturn(10L);
        when(sites.find(LAB, 10L)).thenReturn(Optional.of(site(10, false)));

        service.create(SUBJECT, oujda());

        verify(sites).create(eq(LAB), any(), eq(false));
    }

    @Test
    void auDelaDeVingtSitesLAjoutEstRefuse() {
        when(sites.countActive(LAB)).thenReturn(SiteService.MAX_SITES);

        assertThatThrownBy(() -> service.create(SUBJECT, oujda()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("20 sites");
        verify(sites, never()).create(anyLong(), any(), anyBoolean());
    }

    @Test
    void leSitePrincipalNeSeSupprimePas() {
        when(sites.find(LAB, 9L)).thenReturn(Optional.of(site(9, true)));

        assertThatThrownBy(() -> service.delete(SUBJECT, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("site principal");
        verify(sites, never()).deactivate(anyLong(), anyLong());
    }

    @Test
    void unAutreSiteSeSupprime() {
        when(sites.find(LAB, 10L)).thenReturn(Optional.of(site(10, false)));

        service.delete(SUBJECT, 10L);

        verify(sites).deactivate(LAB, 10L);
    }

    @Test
    void leSiteDUnAutreLaboratoireEstIntrouvable() {
        when(sites.find(LAB, 99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.setMain(SUBJECT, 99L))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("SITE_NOT_FOUND");
        verify(sites, never()).setMain(anyLong(), anyLong());
    }

    @Test
    void changerDeSitePrincipalRenvoieLaListe() {
        when(sites.find(LAB, 10L)).thenReturn(Optional.of(site(10, false)));
        when(sites.list(LAB)).thenReturn(List.of(site(10, true), site(9, false)));

        service.setMain(SUBJECT, 10L);

        verify(sites).setMain(LAB, 10L);
    }
}

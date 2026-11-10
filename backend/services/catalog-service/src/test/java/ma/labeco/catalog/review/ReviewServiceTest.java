package ma.labeco.catalog.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import ma.labeco.catalog.application.port.IdentityPort;
import ma.labeco.catalog.application.port.IdentityPort.LabProfile;
import ma.labeco.catalog.application.port.OrderPort;
import ma.labeco.catalog.review.ReviewDtos.MyReview;
import ma.labeco.catalog.review.ReviewDtos.OwnReview;
import ma.labeco.catalog.review.ReviewDtos.ReviewInput;
import ma.labeco.catalog.review.ReviewRepository.NewReview;
import ma.labeco.catalog.review.ReviewRepository.ReviewedProduct;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.JwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.oauth2.jwt.Jwt;

class ReviewServiceTest {

    private static final UUID AUTHOR = UUID.fromString("7d1f6a52-3c1e-4c5b-9b55-0d3c2e1f0a11");
    private static final ReviewedProduct ACETONITRILE =
            new ReviewedProduct(42L, List.of("ACN-HPLC-1000", "ACN-HPLC-2500"));
    private static final ReviewInput INPUT =
            new ReviewInput(5, "  Très pur  ", "  Aucun pic parasite en gradient.  ");

    private ReviewRepository repository;
    private OrderPort orders;
    private IdentityPort identity;
    private ReviewService service;

    @BeforeEach
    void setUp() {
        repository = mock(ReviewRepository.class);
        orders = mock(OrderPort.class);
        identity = mock(IdentityPort.class);
        service = new ReviewService(repository, orders, identity);
        when(repository.product("acetonitrile")).thenReturn(Optional.of(ACETONITRILE));
    }

    private static Jwt token(String role, Long organizationId) {
        Jwt.Builder jwt = Jwt.withTokenValue("jeton-du-client")
                .header("alg", "HS256")
                .subject(AUTHOR.toString())
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .claim(JwtKeys.ROLE_CLAIM, role);
        if (organizationId != null) {
            jwt.claim(JwtKeys.ORG_CLAIM, organizationId);
        }
        return jwt.build();
    }

    private static Jwt client() {
        return token("client", 7L);
    }

    @Test
    void unLaboratoireQuiARecuLeProduitPeutLeNoter() {
        when(orders.deliveredRefs("jeton-du-client", ACETONITRILE.refs())).thenReturn(List.of("ACN-HPLC-2500"));
        when(identity.profile("jeton-du-client"))
                .thenReturn(Optional.of(new LabProfile("Laboratoire d'analyses médicales", " Casablanca ")));
        when(repository.own(42L, AUTHOR)).thenReturn(Optional.empty(),
                Optional.of(new OwnReview(5, "Très pur", "Aucun pic parasite en gradient.", "pending", Instant.now())));

        MyReview result = service.submit("acetonitrile", INPUT, client());

        ArgumentCaptor<NewReview> saved = ArgumentCaptor.forClass(NewReview.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue()).isEqualTo(new NewReview(42L, 7L, AUTHOR,
                "Laboratoire d'analyses médicales — Casablanca", 5, "Très pur", "Aucun pic parasite en gradient."));
        assertThat(result.eligible()).isTrue();
        assertThat(result.review().status()).isEqualTo("pending");
    }

    @Test
    void sansLivraisonLAvisEstRefuse() {
        when(repository.own(42L, AUTHOR)).thenReturn(Optional.empty());
        when(orders.deliveredRefs(anyString(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.submit("acetonitrile", INPUT, client()))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("NOT_DELIVERED");
        verify(repository, never()).save(any());
    }

    @Test
    void modifierSonAvisNeRedemandePasLesCommandes() {
        when(repository.own(42L, AUTHOR)).thenReturn(
                Optional.of(new OwnReview(4, null, "Bon produit, livraison rapide.", "published", Instant.now())));
        when(identity.profile(anyString())).thenReturn(Optional.empty());

        service.submit("acetonitrile", INPUT, client());

        verifyNoInteractions(orders);
        ArgumentCaptor<NewReview> saved = ArgumentCaptor.forClass(NewReview.class);
        verify(repository).save(saved.capture());
        // identity-service muet : signature générique plutôt qu'un refus.
        assertThat(saved.getValue().authorLabel()).isEqualTo(ReviewService.DEFAULT_AUTHOR);
    }

    @Test
    void lAdministrationNEcritPasDAvis() {
        assertThatThrownBy(() -> service.submit("acetonitrile", INPUT, token("admin", null)))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("CLIENTS_ONLY");
        verifyNoInteractions(orders);
    }

    @Test
    void laFicheDitSiLeClientPeutDonnerSonAvis() {
        when(repository.own(42L, AUTHOR)).thenReturn(Optional.empty());
        when(orders.deliveredRefs(anyString(), any())).thenReturn(List.of());

        assertThat(service.mine("acetonitrile", client())).isEqualTo(new MyReview(false, null));

        when(orders.deliveredRefs(anyString(), any())).thenReturn(List.of("ACN-HPLC-1000"));
        assertThat(service.mine("acetonitrile", client())).isEqualTo(new MyReview(true, null));
    }

    @Test
    void unProduitInconnuRepond404() {
        when(repository.product("disparu")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.published("disparu"))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("PRODUCT_NOT_FOUND");
    }

    @Test
    void laModerationPublieOuRefuseSeulement() {
        assertThatThrownBy(() -> service.moderate(3L, "pending"))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("INVALID_STATUS");
        verify(repository, never()).moderate(eq(3L), anyString());

        when(repository.moderate(3L, "published")).thenReturn(false);
        assertThatThrownBy(() -> service.moderate(3L, "published"))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("REVIEW_NOT_FOUND");
    }

    @Test
    void laSignatureOmetLesPartiesInconnues() {
        assertThat(ReviewService.labelOf(new LabProfile("CHU / Hôpital public", ""))).isEqualTo("CHU / Hôpital public");
        assertThat(ReviewService.labelOf(new LabProfile(null, "Rabat"))).isEqualTo("Rabat");
        assertThat(ReviewService.labelOf(new LabProfile(" ", null))).isEqualTo(ReviewService.DEFAULT_AUTHOR);
    }

    @Test
    void unFiltreDeModerationInconnuEstRefuse() {
        assertThatThrownBy(() -> service.forModeration("spam"))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("INVALID_STATUS");
        service.forModeration(" ");
        verify(repository).forModeration(null, ReviewService.MODERATION_LIMIT);
    }
}

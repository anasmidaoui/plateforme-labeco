package ma.labeco.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.application.CurrentClient.Client;
import ma.labeco.identity.infrastructure.AccountRepository;
import ma.labeco.identity.infrastructure.FavoriteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FavoriteServiceTest {

    private static final String SUBJECT = "7a1c5e0e-2b8f-4c61-9d0a-3f5b2c8e1d47";

    private FavoriteRepository favorites;
    private FavoriteService service;

    @BeforeEach
    void setUp() {
        favorites = mock(FavoriteRepository.class);
        CurrentClient current = mock(CurrentClient.class);
        when(current.of(SUBJECT)).thenReturn(new Client(42L, 3L));
        service = new FavoriteService(favorites, current);
    }

    @Test
    void lePremierFavoriCreeLaListePersonnelle() {
        when(favorites.personalList(42L)).thenReturn(Optional.empty());
        when(favorites.createPersonalList(3L, 42L)).thenReturn(8L);

        service.add(SUBJECT, 1234L);

        verify(favorites).add(8L, 1234L);
    }

    @Test
    void lesFavorisSuivantsRejoignentLaMemeListe() {
        when(favorites.personalList(42L)).thenReturn(Optional.of(8L));

        service.add(SUBJECT, 1234L);

        verify(favorites, never()).createPersonalList(anyLong(), anyLong());
        verify(favorites).add(8L, 1234L);
    }

    @Test
    void auDelaDeLaLimiteLAjoutEstRefuse() {
        when(favorites.personalList(42L)).thenReturn(Optional.of(8L));
        when(favorites.count(8L)).thenReturn(FavoriteService.MAX_FAVORITES);

        assertThatThrownBy(() -> service.add(SUBJECT, 1234L)).isInstanceOf(BusinessException.class);
        verify(favorites, never()).add(anyLong(), anyLong());
    }

    @Test
    void laListeRenvoieDesIdentifiantsDeCarte() {
        when(favorites.variantIds(42L)).thenReturn(List.of(1234L, 99L));

        assertThat(service.list(SUBJECT)).containsExactly("1234", "99");
    }

    @Test
    void unAdministrateurNAPasDeFavoris() {
        AccountRepository accounts = mock(AccountRepository.class);
        CurrentClient real = new CurrentClient(accounts);
        UUID admin = UUID.randomUUID();
        when(accounts.findByPublicId(admin)).thenReturn(Optional.of(new AccountRepository.Account(
                7L, admin, "admin@labeco.ma", "hash", "Yassine", "Benali", null, null, "admin", null, true, 0,
                null, null, null, null, null, null, null, null, null)));

        assertThatThrownBy(() -> real.of(admin.toString()))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("CLIENT_ONLY");
    }
}

package ma.labeco.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;
import ma.labeco.identity.application.AdminBootstrap.Outcome;
import ma.labeco.identity.infrastructure.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Premier administrateur : une adresse configurée, aucun mot de passe connu de quiconque. */
class AdminBootstrapTest {

    private static final String EMAIL = "nadia.alaoui@labeco.example";

    /** Coût BCrypt minimal : le test vérifie la logique, pas la résistance du haché. */
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(4);
    private AccountRepository accounts;
    private AuthService auth;

    @BeforeEach
    void setUp() {
        accounts = mock(AccountRepository.class);
        auth = mock(AuthService.class);
        when(accounts.createAdmin(anyString(), anyString(), anyString(), anyString())).thenReturn(UUID.randomUUID());
    }

    private AdminBootstrap bootstrap(String email, String firstName, String lastName) {
        return new AdminBootstrap(accounts, passwords, auth, email, firstName, lastName);
    }

    private AdminBootstrap bootstrap(String email) {
        return bootstrap(email, "Nadia", "Alaoui");
    }

    @Test
    void sansAdresseConfigureeRienNEstFait() {
        assertThat(bootstrap("").bootstrap()).isEqualTo(Outcome.DISABLED);
        assertThat(bootstrap("   ").bootstrap()).isEqualTo(Outcome.DISABLED);
        assertThat(bootstrap(null).bootstrap()).isEqualTo(Outcome.DISABLED);
        verifyNoInteractions(accounts, auth);
    }

    @Test
    void creeUnAdministrateurDontPersonneNeConnaitLeMotDePasseEtEnvoieLeLienPourLeChoisir() {
        assertThat(bootstrap(EMAIL).bootstrap()).isEqualTo(Outcome.CREATED);

        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(accounts).createAdmin(eq(EMAIL), hash.capture(), eq("Nadia"), eq("Alaoui"));
        // Un haché bcrypt, jamais un mot de passe en clair, et aucun mot de passe prévisible.
        assertThat(hash.getValue()).startsWith("$2a$");
        for (String guess : new String[] {"labeco", "admin", "", EMAIL, "Administrateur"}) {
            assertThat(passwords.matches(guess, hash.getValue())).as(guess).isFalse();
        }
        // Le lien « choisir votre mot de passe » : le parcours « mot de passe oublié ».
        verify(auth).requestPasswordReset(EMAIL);
    }

    @Test
    void chaqueAmorcageTireUnMotDePasseDifferent() {
        bootstrap(EMAIL).bootstrap();
        bootstrap("autre.admin@labeco.example").bootstrap();

        ArgumentCaptor<String> hashes = ArgumentCaptor.forClass(String.class);
        verify(accounts, org.mockito.Mockito.times(2)).createAdmin(anyString(), hashes.capture(), anyString(),
                anyString());
        String first = hashes.getAllValues().get(0);
        String second = hashes.getAllValues().get(1);
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void lAdresseEstNormaliseeCommeALaConnexion() {
        bootstrap("  Nadia.Alaoui@LabEco.Example ").bootstrap();
        verify(accounts).createAdmin(eq(EMAIL), anyString(), anyString(), anyString());
        verify(auth).requestPasswordReset(EMAIL);
    }

    @Test
    void unCompteExistantNEstJamaisModifieNiPromuNiReinitialise() {
        when(accounts.emailTaken(EMAIL)).thenReturn(true);

        assertThat(bootstrap(EMAIL).bootstrap()).isEqualTo(Outcome.ALREADY_EXISTS);

        verify(accounts, never()).createAdmin(anyString(), anyString(), anyString(), anyString());
        verify(accounts, never()).changePassword(org.mockito.ArgumentMatchers.anyLong(), anyString());
        verifyNoInteractions(auth);
    }

    @Test
    void uneCreationConcurrenteParUneAutreInstanceNEstPasUneErreur() {
        when(accounts.createAdmin(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new DuplicateKeyException("app_user_email_key"));

        assertThat(bootstrap(EMAIL).bootstrap()).isEqualTo(Outcome.ALREADY_EXISTS);
        verifyNoInteractions(auth);
    }

    @Test
    void uneAdresseInvalideBloqueLeDemarrageSansEtreCitee() {
        for (String invalid : new String[] {"pas-une-adresse", "admin@", "@labeco.ma", "a b@labeco.ma", "admin@labeco"}) {
            assertThatThrownBy(() -> bootstrap(invalid).bootstrap())
                    .as(invalid)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("BOOTSTRAP_ADMIN_EMAIL")
                    .hasMessageNotContaining(invalid);
        }
        verifyNoInteractions(accounts, auth);
    }

    @Test
    void prenomEtNomOntDesValeursParDefaut() {
        bootstrap(EMAIL, null, " ").bootstrap();
        verify(accounts).createAdmin(eq(EMAIL), anyString(), eq("Administrateur"), eq("LabEco"));
    }
}

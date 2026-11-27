package ma.labeco.identity.application;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import ma.labeco.identity.infrastructure.AccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Premier administrateur d'une base de production, sans mot de passe écrit
 * nulle part : ni dans le code, ni dans git, ni dans l'environnement.
 *
 * <p>L'exploitant donne seulement une ADRESSE (BOOTSTRAP_ADMIN_EMAIL), qui
 * n'est pas un secret. Au démarrage, si aucun compte n'a cette adresse :
 * <ol>
 *   <li>le compte administrateur est créé avec un mot de passe aléatoire que
 *       personne ne connaît (haché aussitôt, jamais journalisé) ;</li>
 *   <li>un lien « choisir votre mot de passe » part à cette adresse : le
 *       parcours « mot de passe oublié » existant (jeton aléatoire de 256 bits,
 *       seul son haché en base, 15 min, usage unique).</li>
 * </ol>
 * Posséder la boîte mail est donc ce qui ouvre le compte. Si le lien expire,
 * « Mot de passe oublié ? » sur la console en envoie un autre.
 *
 * <p>Sans effet si l'adresse a déjà un compte, quel qu'il soit : un compte
 * existant n'est jamais modifié, ni promu administrateur, ni réinitialisé.
 * Relancer le service avec la variable encore présente ne fait donc rien ;
 * la retirer après usage reste la règle.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    /** Réglage tel que l'exploitant le voit. */
    static final String SETTING = "BOOTSTRAP_ADMIN_EMAIL (labeco.bootstrap-admin.email)";

    /** Une adresse plausible : un @, un domaine avec un point, aucun espace. */
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private static final SecureRandom RANDOM = new SecureRandom();

    public enum Outcome {
        /** BOOTSTRAP_ADMIN_EMAIL absent : rien à faire. */
        DISABLED,
        /** Un compte a déjà cette adresse : il n'est pas touché. */
        ALREADY_EXISTS,
        /** Compte administrateur créé, lien de choix du mot de passe envoyé. */
        CREATED
    }

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final AuthService auth;
    private final String email;
    private final String firstName;
    private final String lastName;

    public AdminBootstrap(AccountRepository accounts, PasswordEncoder passwords, AuthService auth,
                          @Value("${labeco.bootstrap-admin.email:}") String email,
                          @Value("${labeco.bootstrap-admin.first-name:Administrateur}") String firstName,
                          @Value("${labeco.bootstrap-admin.last-name:LabEco}") String lastName) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.auth = auth;
        this.email = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        this.firstName = orDefault(firstName, "Administrateur");
        this.lastName = orDefault(lastName, "LabEco");
    }

    @Override
    public void run(ApplicationArguments args) {
        bootstrap();
    }

    /**
     * @throws IllegalStateException si l'adresse configurée n'en est pas une :
     *     mieux vaut un service qui ne démarre pas qu'un amorçage ignoré en silence
     */
    public Outcome bootstrap() {
        if (email.isEmpty()) {
            return Outcome.DISABLED;
        }
        if (!EMAIL.matcher(email).matches()) {
            // L'adresse n'est pas citée : la variable a pu recevoir autre chose par erreur.
            throw new IllegalStateException(SETTING + " n'est pas une adresse e-mail valide.");
        }
        if (accounts.emailTaken(email)) {
            log.info("Premier administrateur : un compte existe deja a l'adresse de {}, il n'est pas modifie. "
                    + "Retirez cette variable de la configuration.", SETTING);
            return Outcome.ALREADY_EXISTS;
        }
        UUID created;
        try {
            created = accounts.createAdmin(email, passwords.encode(unguessableSecret()), firstName, lastName);
        } catch (DuplicateKeyException e) {
            // Une autre instance l'a créé au même instant.
            return Outcome.ALREADY_EXISTS;
        }
        auth.requestPasswordReset(email);
        log.warn("Premier administrateur cree (compte {}) : un lien pour choisir son mot de passe part a l'adresse "
                + "de {}, valable {} min ; ensuite, « Mot de passe oublie ? » sur la console. Retirez cette "
                + "variable de la configuration.", created, SETTING, AuthService.RESET_VALIDITY.toMinutes());
        return Outcome.CREATED;
    }

    /** 256 bits aléatoires : haché aussitôt, jamais conservé ni journalisé. */
    private static String unguessableSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}

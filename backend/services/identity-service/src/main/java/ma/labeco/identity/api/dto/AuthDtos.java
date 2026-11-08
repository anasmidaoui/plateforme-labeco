package ma.labeco.identity.api.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * Contrats de l'API d'authentification. Les noms de champs sont ceux du front
 * (models/user.ts) : RegistrationPayload, User et AuthSession.
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    /** Inscription « Laboratoire Pro » : memes regles que le formulaire, verifiees a nouveau ici. */
    public record RegisterRequest(
            @NotBlank(message = "La raison sociale est obligatoire.")
            @Size(min = 2, max = 200, message = "La raison sociale doit faire entre 2 et 200 caractères.")
            String company,
            @NotBlank(message = "L'ICE est obligatoire.")
            @Pattern(regexp = "\\d{15}", message = "L'ICE doit comporter exactement 15 chiffres.")
            String ice,
            @NotBlank(message = "Le type de laboratoire est obligatoire.")
            String laboratoryType,
            @NotBlank(message = "L'adresse est obligatoire.")
            String address,
            @NotBlank(message = "La ville est obligatoire.")
            String city,
            @NotBlank(message = "Le code postal est obligatoire.")
            @Pattern(regexp = "\\d{5}", message = "Le code postal doit comporter 5 chiffres.")
            String postalCode,
            @NotBlank(message = "Le prénom est obligatoire.")
            String firstName,
            @NotBlank(message = "Le nom est obligatoire.")
            String lastName,
            /** Fonction de l'interlocuteur (« Responsable achats »…), pas un role d'acces. */
            @NotBlank(message = "La fonction est obligatoire.")
            String role,
            @NotBlank(message = "L'e-mail professionnel est obligatoire.")
            @Email(message = "L'e-mail professionnel n'est pas valide.")
            String email,
            @NotBlank(message = "Le téléphone est obligatoire.")
            @Pattern(regexp = "[+0-9 ]{9,20}", message = "Le téléphone n'est pas valide.")
            String phone,
            @NotBlank(message = "Le mot de passe est obligatoire.")
            @Size(min = 8, message = "Le mot de passe doit faire au moins 8 caractères.")
            String password,
            @AssertTrue(message = "Les conditions générales doivent être acceptées.")
            boolean acceptsTerms,
            boolean wantsNewsletter) {
    }

    /** @param space « boutique » (par defaut) ou « console » : voir LoginSpace */
    public record LoginRequest(
            @NotBlank(message = "L'e-mail est obligatoire.") String email,
            @NotBlank(message = "Le mot de passe est obligatoire.") String password,
            String space) {
    }

    public record PasswordResetRequest(
            @NotBlank(message = "L'e-mail est obligatoire.")
            @Email(message = "L'e-mail n'est pas valide.")
            String email) {
    }

    /** Nouveau mot de passe, avec le jeton recu par e-mail. */
    public record PasswordResetConfirm(
            @NotBlank(message = "Le lien est incomplet : ouvrez celui reçu par e-mail.") String token,
            @NotBlank(message = "Le mot de passe est obligatoire.")
            @Size(min = 8, message = "Le mot de passe doit faire au moins 8 caractères.")
            String password) {
    }

    /** Forme du type User du front. */
    public record UserView(
            String id,
            String firstName,
            String lastName,
            String email,
            String role,
            String company,
            String ice,
            String laboratoryType,
            String city,
            String phone,
            BigDecimal creditLimit,
            BigDecimal creditUsed,
            String accountManager,
            /** Statut du laboratoire (en-validation, active…) ; vide pour l'administration. */
            String organizationStatus,
            /** Delai de paiement accorde au laboratoire, en jours. */
            int paymentTermsDays) {
    }

    /** Forme du type AuthSession du front ; expiresAt en millisecondes, comme Date.now(). */
    public record SessionView(UserView user, String token, long expiresAt) {
    }
}

package ma.labeco.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Contrats de la page « Assistance & Contact ». */
public final class ContactDtos {

    private ContactDtos() {
    }

    /**
     * Message envoye depuis le site, avec ou sans compte.
     *
     * @param website champ piege, cache aux humains : un robot qui remplit tout
     *                le renseigne, et son message est ignore sans le lui dire
     */
    public record ContactRequest(
            @NotBlank(message = "Choisissez l'objet de votre demande.")
            @Pattern(regexp = "commercial|commande|sav|catalogue|compte|autre",
                    message = "Objet de demande inconnu.")
            String subject,
            @NotBlank(message = "Indiquez votre nom.") @Size(max = 120, message = "Nom trop long.") String name,
            @NotBlank(message = "Indiquez votre adresse e-mail.")
            @Email(message = "Adresse e-mail invalide.")
            @Size(max = 160, message = "Adresse e-mail trop longue.")
            String email,
            @Size(max = 30, message = "Numéro de téléphone trop long.") String phone,
            @Size(max = 160, message = "Nom d'établissement trop long.") String company,
            @Size(max = 40, message = "Référence de commande trop longue.") String orderReference,
            @NotBlank(message = "Écrivez votre message.")
            @Size(min = 10, max = 5000, message = "Votre message doit faire entre 10 et 5 000 caractères.")
            String message,
            String website) {
    }

    /** Accuse de reception affiche a l'ecran. */
    public record ContactReceipt(String reference) {
    }

    /** Message tel que liste dans la console d'administration. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ContactMessage(
            String id,
            String reference,
            String subject,
            String name,
            String email,
            String phone,
            String company,
            String orderReference,
            String message,
            String receivedAt,
            String handledAt,
            String handledNote) {
    }

    public record HandledChange(@Size(max = 1000) String note) {
    }
}

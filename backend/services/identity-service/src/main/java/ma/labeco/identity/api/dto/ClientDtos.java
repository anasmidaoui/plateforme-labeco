package ma.labeco.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** Contrats de la page « Clients » de la console d'administration. */
public final class ClientDtos {

    private ClientDtos() {
    }

    /**
     * Compte client tel que liste dans la console.
     *
     * @param id                  identifiant public (UUID), jamais l'id interne
     * @param organizationMembers comptes rattaches au meme laboratoire, celui-ci compris
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ClientView(
            String id,
            String email,
            String firstName,
            String lastName,
            String phone,
            String jobTitle,
            String orgRole,
            String company,
            String ice,
            String city,
            String organizationStatus,
            /** Encours autorise au laboratoire, en DH ; 0 tant qu'il n'est pas valide. */
            BigDecimal creditLimit,
            int paymentTermsDays,
            int organizationMembers,
            boolean active,
            String createdAt,
            String lastLoginAt) {
    }

    public record ActiveChange(@NotNull(message = "Indiquez si le compte doit être actif.") Boolean active) {
    }

    /** Conditions accordees au laboratoire a sa validation. */
    public record OrganizationValidation(
            @NotNull(message = "Indiquez l'encours autorisé.")
            @DecimalMin(value = "0", message = "L'encours autorisé ne peut pas être négatif.")
            @Digits(integer = 10, fraction = 2, message = "Encours autorisé invalide : 10 chiffres et 2 décimales au plus.")
            BigDecimal creditLimit,
            @NotNull(message = "Indiquez le délai de paiement.")
            @Min(value = 0, message = "Le délai de paiement ne peut pas être négatif.")
            @Max(value = 180, message = "Le délai de paiement ne peut pas dépasser 180 jours.")
            Integer paymentTermsDays) {
    }

    /**
     * Ce qui a ete supprime.
     *
     * @param organizationDeleted le laboratoire n'avait plus aucun compte : il a ete supprime aussi
     */
    public record ClientDeletion(String email, String company, boolean organizationDeleted) {
    }
}

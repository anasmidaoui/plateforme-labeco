package ma.labeco.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotNull;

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
            int organizationMembers,
            boolean active,
            String createdAt,
            String lastLoginAt) {
    }

    public record ActiveChange(@NotNull(message = "Indiquez si le compte doit être actif.") Boolean active) {
    }

    /**
     * Ce qui a ete supprime.
     *
     * @param organizationDeleted le laboratoire n'avait plus aucun compte : il a ete supprime aussi
     */
    public record ClientDeletion(String email, String company, boolean organizationDeleted) {
    }
}

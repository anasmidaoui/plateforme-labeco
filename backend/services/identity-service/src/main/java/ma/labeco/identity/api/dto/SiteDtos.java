package ma.labeco.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Sites de livraison d'un laboratoire, geres depuis l'espace client. */
public final class SiteDtos {

    private SiteDtos() {
    }

    /**
     * @param main site principal : propose d'abord a la commande, il sert
     *             aussi d'adresse de facturation par defaut
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SiteView(
            String id,
            String label,
            String contactName,
            String phone,
            String address,
            String city,
            String postalCode,
            boolean main) {
    }

    public record SiteRequest(
            @NotBlank(message = "Donnez un nom au site, par exemple « Laboratoire central ».")
            @Size(max = 80, message = "Nom du site trop long : 80 caractères au plus.")
            String label,
            @Size(max = 120, message = "Nom du contact trop long : 120 caractères au plus.")
            String contactName,
            @Pattern(regexp = "^$|^[+0-9 ]{9,20}$", message = "Numéro de téléphone invalide.")
            String phone,
            @NotBlank(message = "Indiquez l'adresse du site.")
            @Size(max = 200, message = "Adresse trop longue : 200 caractères au plus.")
            String address,
            @NotBlank(message = "Indiquez la ville.")
            @Size(max = 80, message = "Nom de ville trop long.")
            String city,
            @NotBlank(message = "Indiquez le code postal.")
            @Pattern(regexp = "^\\d{5}$", message = "Code postal à 5 chiffres.")
            String postalCode) {
    }
}

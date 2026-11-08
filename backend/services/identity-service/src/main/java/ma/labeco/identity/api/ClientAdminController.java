package ma.labeco.identity.api;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import ma.labeco.identity.api.dto.ClientDtos.ActiveChange;
import ma.labeco.identity.api.dto.ClientDtos.ClientDeletion;
import ma.labeco.identity.api.dto.ClientDtos.ClientView;
import ma.labeco.identity.api.dto.ClientDtos.OrganizationValidation;
import ma.labeco.identity.application.ClientAdminService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Page « Clients » de la console : administration seulement (voir
 * SecurityConfig). Relayee par la console, jamais par la boutique.
 */
@RestController
@RequestMapping("/api/identity/admin/clients")
public class ClientAdminController {

    private final ClientAdminService clients;

    public ClientAdminController(ClientAdminService clients) {
        this.clients = clients;
    }

    @GetMapping
    public List<ClientView> list() {
        return clients.list();
    }

    /** Laboratoire du client valide : statut « actif », encours et delai de paiement accordes. */
    @PostMapping("/{id}/organization/validation")
    public ClientView validateOrganization(@PathVariable UUID id, @Valid @RequestBody OrganizationValidation validation) {
        return clients.validateOrganization(id, validation.creditLimit(), validation.paymentTermsDays());
    }

    @PatchMapping("/{id}/active")
    public ClientView setActive(@PathVariable UUID id, @Valid @RequestBody ActiveChange change) {
        return clients.setActive(id, change.active());
    }

    @DeleteMapping("/{id}")
    public ClientDeletion delete(@PathVariable UUID id) {
        return clients.delete(id);
    }
}

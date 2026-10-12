package ma.labeco.identity.api;

import jakarta.validation.Valid;
import java.util.List;
import ma.labeco.identity.api.dto.ContactDtos.ContactMessage;
import ma.labeco.identity.api.dto.ContactDtos.ContactReceipt;
import ma.labeco.identity.api.dto.ContactDtos.ContactRequest;
import ma.labeco.identity.api.dto.ContactDtos.HandledChange;
import ma.labeco.identity.application.ContactService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Page « Assistance & Contact ». L'envoi est ouvert a tous ; la lecture des
 * messages est reservee a l'administration (voir SecurityConfig).
 */
@RestController
@RequestMapping("/api/contact")
public class ContactController {

    private final ContactService contact;

    public ContactController(ContactService contact) {
        this.contact = contact;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ContactReceipt submit(@Valid @RequestBody ContactRequest request) {
        return contact.submit(request);
    }

    @GetMapping("/messages")
    public List<ContactMessage> messages() {
        return contact.latest();
    }

    @PatchMapping("/messages/{id}/traite")
    public ContactMessage markHandled(@PathVariable long id, @Valid @RequestBody(required = false) HandledChange change) {
        return contact.markHandled(id, change == null ? null : change.note());
    }
}

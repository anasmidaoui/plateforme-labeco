package ma.labeco.billing.api;

import jakarta.validation.Valid;
import java.util.List;
import ma.labeco.billing.api.dto.InvoiceDtos.CreateInvoice;
import ma.labeco.billing.api.dto.InvoiceDtos.Invoice;
import ma.labeco.billing.api.dto.InvoiceDtos.Outstanding;
import ma.labeco.billing.api.dto.InvoiceDtos.StatusChange;
import ma.labeco.billing.application.InvoiceService;
import ma.labeco.common.security.Caller;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API des factures, reservee aux comptes connectes (voir SecurityConfig).
 * Le laboratoire du client vient du jeton, jamais de la requete.
 */
@RestController
@RequestMapping("/api/invoices")
public class InvoiceController {

    private final InvoiceService invoices;

    public InvoiceController(InvoiceService invoices) {
        this.invoices = invoices;
    }

    @GetMapping
    public List<Invoice> list(@AuthenticationPrincipal Jwt jwt) {
        return invoices.list(Caller.from(jwt));
    }

    /** Encours : factures emises non reglees, dont celles en retard. */
    @GetMapping("/encours")
    public Outstanding outstanding(@AuthenticationPrincipal Jwt jwt) {
        return invoices.outstanding(Caller.from(jwt));
    }

    @GetMapping("/{id}")
    public Invoice get(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        return invoices.get(id, Caller.from(jwt));
    }

    /** Facture une commande expediee ou livree. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Invoice issue(@Valid @RequestBody CreateInvoice request, @AuthenticationPrincipal Jwt jwt) {
        return invoices.issue(request.orderId(), jwt.getTokenValue());
    }

    /** Reglement (« payee ») ou annulation (« annulee », motif obligatoire). */
    @PatchMapping("/{id}/status")
    public Invoice changeStatus(@PathVariable long id, @Valid @RequestBody StatusChange change) {
        return invoices.close(id, change.status(), change.note());
    }
}

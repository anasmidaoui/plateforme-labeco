package ma.labeco.billing.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import ma.labeco.billing.api.dto.InvoiceDtos.Invoice;
import ma.labeco.billing.api.dto.InvoiceDtos.InvoiceLine;
import ma.labeco.billing.api.dto.InvoiceDtos.Outstanding;
import ma.labeco.billing.application.port.OrderPort;
import ma.labeco.billing.application.port.OrderPort.Line;
import ma.labeco.billing.application.port.OrderPort.OrderToInvoice;
import ma.labeco.billing.domain.InvoiceRules;
import ma.labeco.billing.domain.InvoiceRules.Totals;
import ma.labeco.billing.domain.InvoiceStatus;
import ma.labeco.billing.domain.PaymentTerms;
import ma.labeco.billing.infrastructure.InvoiceRepository;
import ma.labeco.billing.infrastructure.InvoiceRepository.NewInvoice;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.Caller;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cas d'usage des factures : emission par l'administration, consultation par le client. */
@Service
public class InvoiceService {

    /** Le calendrier des echeances est celui du Maroc, pas le fuseau du serveur. */
    static final ZoneId MOROCCO = ZoneId.of("Africa/Casablanca");

    private final InvoiceRepository invoices;
    private final OrderPort orders;
    private final Clock clock;

    public InvoiceService(InvoiceRepository invoices, OrderPort orders, Clock clock) {
        this.invoices = invoices;
        this.orders = orders;
        this.clock = clock;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(MOROCCO));
    }

    /** L'administration voit tout ; un client, les factures de son laboratoire. */
    public List<Invoice> list(Caller caller) {
        return caller.admin()
                ? invoices.findAll(today())
                : invoices.findByOrganization(caller.organizationId(), today());
    }

    /** La facture d'un autre laboratoire repond « introuvable », comme les commandes. */
    public Invoice get(long id, Caller caller) {
        return (caller.admin()
                ? invoices.findById(id, today())
                : invoices.findByIdForOrganization(id, caller.organizationId(), today()))
                .orElseThrow(() -> notFound(id));
    }

    public Outstanding outstanding(Caller caller) {
        return invoices.outstanding(caller.admin() ? null : caller.organizationId(), today());
    }

    /**
     * Emet la facture d'une commande expediee ou livree. Tout est recopie de la
     * commande : une facture ne change plus une fois emise, meme si la commande
     * evolue ensuite.
     *
     * @param bearerToken jeton de l'administrateur, transmis a order-service
     */
    @Transactional
    public Invoice issue(long orderId, String bearerToken) {
        OrderToInvoice order = orders.orderToInvoice(orderId, bearerToken);
        InvoiceRules.requireInvoiceable(order.reference(), order.status());
        invoices.activeInvoiceNumber(orderId).ifPresent(number -> {
            throw new BusinessException("ALREADY_INVOICED",
                    "La commande %s est déjà facturée (%s).".formatted(order.reference(), number));
        });
        InvoiceRules.requireConsistent(order.reference(),
                new Totals(order.subtotalHt(), order.volumeDiscount(), order.shippingHt(),
                        order.totalHt(), order.vatAmount(), order.totalTtc()),
                order.lines().stream().map(Line::lineTotalHt).toList());

        LocalDate issuedOn = today();
        String number = InvoiceRules.number(issuedOn.getYear(), invoices.nextNumber(issuedOn.getYear()));
        long id = invoices.insert(new NewInvoice(
                order.id(),
                order.reference(),
                order.organizationId(),
                number,
                issuedOn,
                PaymentTerms.dueDate(order.paymentMethod(), issuedOn),
                order.paymentMethod(),
                order.purchaseOrderNumber(),
                order.billingCompany(),
                order.billingIce(),
                order.billingAddress(),
                order.billingCity(),
                order.subtotalHt(),
                order.volumeDiscount(),
                order.shippingHt(),
                order.totalHt(),
                order.vatAmount(),
                order.totalTtc(),
                order.lines().stream()
                        .map(line -> new InvoiceLine(line.ref(), line.name(), line.quantity(),
                                line.unitPriceHt(), line.taxRate(), line.lineTotalHt()))
                        .toList()));
        return invoices.findById(id, issuedOn).orElseThrow(() -> notFound(id));
    }

    /**
     * Enregistre le reglement d'une facture, ou l'annule (avec un motif). Une
     * facture annulee libere sa commande, qui peut etre refacturee.
     */
    @Transactional
    public Invoice close(long id, String targetCode, String note) {
        InvoiceStatus target = InvoiceStatus.fromCode(targetCode).orElseThrow(() ->
                new BusinessException("INVALID_STATUS", "Statut inconnu : " + targetCode));
        InvoiceStatus current = invoices.storedStatus(id).orElseThrow(() -> notFound(id));
        String cleanNote = note == null || note.isBlank() ? null : note.trim();

        if (!current.canTransitionTo(target)) {
            throw new BusinessException("INVALID_TRANSITION",
                    "Une facture « %s » ne peut pas passer à « %s ».".formatted(current.label(), target.label()));
        }
        if (target == InvoiceStatus.ANNULEE && cleanNote == null) {
            throw new BusinessException("REASON_REQUIRED", "Indiquez le motif de l'annulation.");
        }
        if (!invoices.close(id, target, cleanNote)) {
            throw new BusinessException("CONCURRENT_UPDATE",
                    "La facture a été modifiée entre-temps, la liste a été rechargée.");
        }
        return invoices.findById(id, today()).orElseThrow(() -> notFound(id));
    }

    private static BusinessException notFound(long id) {
        return new BusinessException("INVOICE_NOT_FOUND", "Facture introuvable : " + id);
    }
}

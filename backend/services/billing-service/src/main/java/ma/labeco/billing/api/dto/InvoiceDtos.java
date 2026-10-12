package ma.labeco.billing.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

/**
 * Contrats des factures. Les noms suivent l'interface {@code Invoice} du front
 * (src/core/models/billing.ts).
 */
public final class InvoiceDtos {

    private InvoiceDtos() {
    }

    /**
     * @param status statut effectif : « en-retard » pour une facture emise dont
     *               l'echeance est passee
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Invoice(
            String id,
            String number,
            String orderId,
            String orderReference,
            String status,
            String issuedAt,
            String dueAt,
            String paidAt,
            String paymentMethod,
            String paymentReference,
            String purchaseOrderNumber,
            String customerCompany,
            String customerIce,
            String billingAddress,
            String billingCity,
            BigDecimal subtotalHt,
            BigDecimal volumeDiscount,
            BigDecimal shippingHt,
            BigDecimal totalHt,
            BigDecimal vatAmount,
            BigDecimal totalTtc,
            String cancelReason,
            List<InvoiceLine> lines) {
    }

    public record InvoiceLine(String ref, String name, int quantity, BigDecimal unitPriceHt,
                              BigDecimal taxRate, BigDecimal lineTotalHt) {
    }

    /** Emission de la facture d'une commande expediee ou livree. */
    public record CreateInvoice(@NotNull Long orderId) {
    }

    /**
     * Reglement ou annulation.
     *
     * @param note reference du reglement (virement, cheque) ou motif d'annulation
     */
    public record StatusChange(@NotBlank String status, String note) {
    }

    /** Encours : ce qui reste du par le laboratoire (ou par tous, pour l'administration). */
    public record Outstanding(BigDecimal outstandingTtc, BigDecimal overdueTtc, int openInvoices, int overdueInvoices) {
    }
}

package ma.labeco.order.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

/**
 * Contrats d'entree et de sortie des commandes.
 *
 * <p>Les noms de champs suivent l'interface {@code Order} du front
 * (src/core/models/commerce.ts) pour qu'aucune couche de traduction ne soit
 * necessaire cote Angular.
 */
public final class OrderDtos {

    private OrderDtos() {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Order(
            String id,
            String reference,
            String date,
            String customerName,
            String customerCompany,
            String status,
            List<OrderLine> lines,
            BigDecimal totalHt,
            BigDecimal totalTtc,
            String paymentMethod,
            String deliveryAddress,
            String tracking,
            String expectedDelivery) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OrderLine(String ref, String name, int quantity, BigDecimal unitPrice, String lot) {
    }

    /** Charge utile du tunnel de commande. */
    public record CreateOrder(
            @NotBlank String deliveryContact,
            String deliveryPhone,
            @NotBlank String deliveryAddress,
            @NotBlank String deliveryCity,
            String deliveryPostalCode,
            String deliveryNotes,
            String purchaseOrderNumber,
            @NotBlank String paymentMethod,
            @NotBlank String billingCompany,
            String billingIce,
            @NotBlank String billingAddress,
            @NotBlank String billingCity,
            @NotEmpty List<@Valid CreateOrderLine> lines) {
    }

    public record CreateOrderLine(
            @NotBlank String ref,
            @NotBlank String name,
            @Min(1) int quantity,
            @NotNull @DecimalMin("0") BigDecimal unitPrice) {
    }

    public record StatusChange(@NotBlank String status, String note) {
    }

    /**
     * Ce que billing-service recopie sur une facture : societe facturee et
     * totaux tels que calcules a la commande, lignes au prix effectivement paye.
     * Reserve a l'administration ; jamais modifie apres coup.
     *
     * @param organizationId null pour une commande de demonstration sans compte
     */
    public record BillingData(
            long id,
            String reference,
            Long organizationId,
            String status,
            String paymentMethod,
            String purchaseOrderNumber,
            String billingCompany,
            String billingIce,
            String billingAddress,
            String billingCity,
            BigDecimal subtotalHt,
            BigDecimal volumeDiscount,
            BigDecimal shippingHt,
            BigDecimal totalHt,
            BigDecimal vatAmount,
            BigDecimal totalTtc,
            List<BillingLine> lines) {
    }

    public record BillingLine(String ref, String name, int quantity, BigDecimal unitPriceHt,
                              BigDecimal taxRate, BigDecimal lineTotalHt) {
    }
}

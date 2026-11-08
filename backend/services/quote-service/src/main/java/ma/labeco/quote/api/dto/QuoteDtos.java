package ma.labeco.quote.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Contrats des devis : demande depuis la boutique, suivi client, traitement par la console. */
public final class QuoteDtos {

    private QuoteDtos() {
    }

    /**
     * Formulaire « Demande de devis B2B », avec ou sans compte.
     *
     * @param website champ piege, cache aux humains : rempli, la demande est ignoree sans le dire
     */
    public record QuoteRequest(
            @NotBlank(message = "Indiquez le nom de votre établissement.")
            @Size(max = 160, message = "Nom d'établissement trop long.") String company,
            @Pattern(regexp = "^$|^\\d{15}$", message = "L'ICE compte 15 chiffres.") String ice,
            @NotBlank(message = "Indiquez le nom du demandeur.")
            @Size(max = 120, message = "Nom du demandeur trop long.") String contactName,
            @NotBlank(message = "Indiquez une adresse e-mail.")
            @Email(message = "Adresse e-mail invalide.")
            @Size(max = 160, message = "Adresse e-mail trop longue.") String email,
            @Size(max = 30, message = "Numéro de téléphone trop long.") String phone,
            @Size(max = 120, message = "Type de structure trop long.") String laboratoryType,
            @Size(max = 120, message = "Ville de livraison trop longue.") String deliveryCity,
            LocalDate deadline,
            @Size(max = 60, message = "Enveloppe budgétaire trop longue.") String budget,
            @Size(max = 3000, message = "Précisions trop longues : 3 000 caractères au plus.") String comment,
            boolean needsTechnicalVisit,
            @Size(max = 50, message = "50 références au plus par demande.") List<@Valid QuoteLineRequest> lines,
            String website) {
    }

    public record QuoteLineRequest(
            @Size(max = 60, message = "Référence trop longue.") String ref,
            @NotBlank(message = "Chaque ligne doit décrire le produit demandé.")
            @Size(max = 300, message = "Désignation trop longue.") String label,
            @Min(value = 1, message = "Quantité minimale : 1.")
            @Max(value = 100000, message = "Quantité trop élevée.") int quantity) {
    }

    /** Ligne telle qu'affichee : meme forme que les lignes de commande du front. */
    public record QuoteLineView(String ref, String name, int quantity, BigDecimal unitPrice) {
    }

    /**
     * Devis tel que lu par le client (son laboratoire) et par la console.
     *
     * @param date      jour de la demande
     * @param totalHt   montant HT net, remise deduite ; 0 tant que le devis n'est pas chiffre
     * @param createdAt instant de la demande (ISO 8601)
     * @param issuedAt  instant d'envoi du devis ; absent tant qu'il n'est pas envoye
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QuoteView(
            String id,
            String reference,
            String date,
            String validUntil,
            String status,
            String customerCompany,
            List<QuoteLineView> lines,
            BigDecimal subtotalHt,
            BigDecimal totalHt,
            BigDecimal negotiatedDiscount,
            String contactName,
            String email,
            String phone,
            String ice,
            String laboratoryType,
            String deliveryCity,
            String deadline,
            String budget,
            String comment,
            boolean needsTechnicalVisit,
            String createdAt,
            String issuedAt) {
    }

    /**
     * Traitement par la console : statut, et chiffrage pour envoyer le devis.
     *
     * @param amountHt    montant HT avant remise ; absent, le chiffrage ne change pas
     * @param discountPct remise negociee en pourcentage
     */
    public record QuoteUpdate(
            @NotBlank(message = "Indiquez le statut du devis.")
            @Pattern(regexp = "brouillon|envoyee|en-negociation|acceptee|expiree", message = "Statut de devis inconnu.")
            String status,
            @DecimalMin(value = "0", message = "Le montant ne peut pas être négatif.")
            @Digits(integer = 10, fraction = 2, message = "Montant invalide.")
            BigDecimal amountHt,
            @DecimalMin(value = "0", message = "La remise ne peut pas être négative.")
            @DecimalMax(value = "99.99", message = "La remise doit rester sous 100 %.")
            BigDecimal discountPct,
            LocalDate validUntil) {
    }
}

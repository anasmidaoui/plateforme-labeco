package ma.labeco.catalog.review;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;

/** Formes JSON des avis, côté boutique et côté console. */
public final class ReviewDtos {

    private ReviewDtos() {
    }

    /** États d'un avis ; seuls les avis « published » sont visibles et comptent dans la note. */
    public static final String PENDING = "pending";
    public static final String PUBLISHED = "published";
    public static final String REJECTED = "rejected";

    /** Avis publié, tel qu'affiché sur la fiche produit. */
    public record PublicReview(long id, int rating, String title, String body, String author, LocalDate date) {
    }

    /** Avis du client connecté sur ce produit, quel que soit son état. */
    public record OwnReview(int rating, String title, String body, String status, Instant updatedAt) {
    }

    /**
     * @param eligible le laboratoire du client a reçu ce produit (ou l'avis existe déjà)
     * @param review son avis, null s'il n'en a pas encore écrit
     */
    public record MyReview(boolean eligible, OwnReview review) {
    }

    public record ReviewInput(
            @NotNull(message = "Choisissez une note de 1 à 5 étoiles.")
            @Min(value = 1, message = "Choisissez une note de 1 à 5 étoiles.")
            @Max(value = 5, message = "Choisissez une note de 1 à 5 étoiles.")
            Integer rating,
            @Size(max = 120, message = "Le titre ne doit pas dépasser 120 caractères.")
            String title,
            @NotBlank(message = "Décrivez votre expérience en quelques mots.")
            @Size(min = 10, max = 2000, message = "Votre avis doit compter entre 10 et 2 000 caractères.")
            String body) {
    }

    /** Avis vu par l'administration, avec le produit concerné. */
    public record ModeratedReview(
            long id,
            String status,
            int rating,
            String title,
            String body,
            String author,
            String productSlug,
            String productName,
            Instant createdAt,
            Instant updatedAt,
            Instant moderatedAt) {
    }

    public record StatusChange(@NotBlank(message = "Indiquez « published » ou « rejected ».") String status) {
    }
}

package ma.labeco.catalog.review;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import ma.labeco.catalog.application.port.IdentityPort;
import ma.labeco.catalog.application.port.IdentityPort.LabProfile;
import ma.labeco.catalog.application.port.OrderPort;
import ma.labeco.catalog.review.ReviewDtos.ModeratedReview;
import ma.labeco.catalog.review.ReviewDtos.MyReview;
import ma.labeco.catalog.review.ReviewDtos.OwnReview;
import ma.labeco.catalog.review.ReviewDtos.PublicReview;
import ma.labeco.catalog.review.ReviewDtos.ReviewInput;
import ma.labeco.catalog.review.ReviewRepository.NewReview;
import ma.labeco.catalog.review.ReviewRepository.ReviewedProduct;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.Caller;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * Avis des laboratoires.
 *
 * <ul>
 *   <li>Seul un client dont le laboratoire a REÇU le produit (commande livrée,
 *       vérifiée auprès d'order-service avec son jeton) peut le noter.</li>
 *   <li>Un avis, nouveau ou modifié, attend la validation de l'administration
 *       avant d'apparaître sur la fiche et de compter dans la note.</li>
 *   <li>Il est signé « type de laboratoire — ville » (profil identity-service),
 *       jamais du nom du client.</li>
 * </ul>
 */
@Service
public class ReviewService {

    static final int PUBLIC_LIMIT = 50;
    static final int MODERATION_LIMIT = 300;
    static final String DEFAULT_AUTHOR = "Laboratoire client";

    private static final Set<String> STATUSES =
            Set.of(ReviewDtos.PENDING, ReviewDtos.PUBLISHED, ReviewDtos.REJECTED);

    private final ReviewRepository reviews;
    private final OrderPort orders;
    private final IdentityPort identity;

    public ReviewService(ReviewRepository reviews, OrderPort orders, IdentityPort identity) {
        this.reviews = reviews;
        this.orders = orders;
        this.identity = identity;
    }

    public List<PublicReview> published(String slug) {
        return reviews.published(product(slug).id(), PUBLIC_LIMIT);
    }

    /** Ce que le client peut faire sur cette fiche : écrire, modifier, ou rien encore. */
    public MyReview mine(String slug, Jwt jwt) {
        clientOf(jwt);
        ReviewedProduct product = product(slug);
        Optional<OwnReview> own = reviews.own(product.id(), authorOf(jwt));
        // Un avis déjà écrit prouve la livraison : inutile de redemander à order-service.
        boolean eligible = own.isPresent() || received(product, jwt);
        return new MyReview(eligible, own.orElse(null));
    }

    /**
     * Les appels aux services voisins ont lieu AVANT l'écriture : aucune
     * connexion à la base n'est retenue pendant qu'on les attend.
     */
    public MyReview submit(String slug, ReviewInput input, Jwt jwt) {
        Caller caller = clientOf(jwt);
        ReviewedProduct product = product(slug);
        UUID author = authorOf(jwt);
        if (reviews.own(product.id(), author).isEmpty() && !received(product, jwt)) {
            throw new BusinessException("NOT_DELIVERED",
                    "Vous pourrez noter ce produit une fois une commande le contenant livrée à votre laboratoire.");
        }
        String label = identity.profile(jwt.getTokenValue()).map(ReviewService::labelOf).orElse(DEFAULT_AUTHOR);
        reviews.save(new NewReview(product.id(), caller.organizationId(), author, label,
                input.rating(), blankToNull(input.title()), input.body().trim()));
        return new MyReview(true, reviews.own(product.id(), author).orElseThrow());
    }

    /** @param status pending, published, rejected ; vide pour tous */
    public List<ModeratedReview> forModeration(String status) {
        String wanted = status == null || status.isBlank() ? null : status.trim();
        if (wanted != null && !STATUSES.contains(wanted)) {
            throw new BusinessException("INVALID_STATUS", "Filtre inconnu : pending, published ou rejected.");
        }
        return reviews.forModeration(wanted, MODERATION_LIMIT);
    }

    public ModeratedReview moderate(long id, String status) {
        String target = status == null ? "" : status.trim();
        if (!ReviewDtos.PUBLISHED.equals(target) && !ReviewDtos.REJECTED.equals(target)) {
            throw new BusinessException("INVALID_STATUS", "Un avis se publie (published) ou se refuse (rejected).");
        }
        if (!reviews.moderate(id, target)) {
            throw new BusinessException("REVIEW_NOT_FOUND", "Cet avis n'existe plus.");
        }
        return reviews.moderated(id).orElseThrow();
    }

    /** « Laboratoire d'analyses médicales — Casablanca », sans les parties inconnues. */
    static String labelOf(LabProfile profile) {
        String label = Stream.of(profile.laboratoryType(), profile.city())
                .filter(part -> part != null && !part.isBlank())
                .map(String::trim)
                .collect(Collectors.joining(" — "));
        return label.isEmpty() ? DEFAULT_AUTHOR : label;
    }

    private boolean received(ReviewedProduct product, Jwt jwt) {
        return !orders.deliveredRefs(jwt.getTokenValue(), product.refs()).isEmpty();
    }

    private ReviewedProduct product(String slug) {
        return reviews.product(slug)
                .orElseThrow(() -> new BusinessException("PRODUCT_NOT_FOUND", "Ce produit n'existe plus au catalogue."));
    }

    /** Les avis viennent des laboratoires clients : l'administration n'en a pas. */
    private static Caller clientOf(Jwt jwt) {
        Caller caller = Caller.from(jwt);
        if (caller.admin()) {
            throw new BusinessException("CLIENTS_ONLY", "Les avis sont réservés aux laboratoires clients.");
        }
        return caller;
    }

    private static UUID authorOf(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (RuntimeException e) {
            throw new BusinessException("SESSION_OUTDATED", "Votre session doit être renouvelée : reconnectez-vous.");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

package ma.labeco.catalog.review;

import jakarta.validation.Valid;
import java.util.List;
import ma.labeco.catalog.review.ReviewDtos.MyReview;
import ma.labeco.catalog.review.ReviewDtos.PublicReview;
import ma.labeco.catalog.review.ReviewDtos.ReviewInput;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Avis côté boutique. La liste publiée est publique ; /my-reviews exige un
 * compte connecté (SecurityConfig), et un compte client (ReviewService).
 */
@RestController
public class ReviewController {

    private final ReviewService reviews;

    public ReviewController(ReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/api/catalog/products/{slug}/reviews")
    public List<PublicReview> published(@PathVariable String slug) {
        return reviews.published(slug);
    }

    @GetMapping("/api/catalog/my-reviews/{slug}")
    public MyReview mine(@PathVariable String slug, @AuthenticationPrincipal Jwt jwt) {
        return reviews.mine(slug, jwt);
    }

    /** Crée ou modifie l'avis du client ; il repasse en attente de validation. */
    @PutMapping("/api/catalog/my-reviews/{slug}")
    public MyReview submit(@PathVariable String slug, @Valid @RequestBody ReviewInput input,
                           @AuthenticationPrincipal Jwt jwt) {
        return reviews.submit(slug, input, jwt);
    }
}

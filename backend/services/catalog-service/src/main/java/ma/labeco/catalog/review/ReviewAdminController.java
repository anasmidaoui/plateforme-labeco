package ma.labeco.catalog.review;

import jakarta.validation.Valid;
import java.util.List;
import ma.labeco.catalog.review.ReviewDtos.ModeratedReview;
import ma.labeco.catalog.review.ReviewDtos.StatusChange;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Modération des avis dans la console (sous /api/catalog/admin : administrateur requis). */
@RestController
@RequestMapping("/api/catalog/admin/reviews")
public class ReviewAdminController {

    private final ReviewService reviews;

    public ReviewAdminController(ReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping
    public List<ModeratedReview> list(@RequestParam(required = false) String status) {
        return reviews.forModeration(status);
    }

    /** Publier (published) ou refuser (rejected) ; la note du produit suit. */
    @PutMapping("/{id}/status")
    public ModeratedReview moderate(@PathVariable long id, @Valid @RequestBody StatusChange change) {
        return reviews.moderate(id, change.status());
    }
}

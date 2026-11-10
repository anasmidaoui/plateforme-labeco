package ma.labeco.catalog.review;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

/**
 * « labeco_reviews_pending » dans Prometheus : les avis qui attendent la
 * modération. Relu à chaque relevé (toutes les 15 s), une requête indexée.
 */
@Component
public class ReviewMetrics implements MeterBinder {

    private final ReviewRepository reviews;

    public ReviewMetrics(ReviewRepository reviews) {
        this.reviews = reviews;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("labeco.reviews.pending", this, ReviewMetrics::pending)
                .description("Avis en attente de modération")
                .register(registry);
    }

    /** Base injoignable : pas de valeur plutôt qu'une erreur dans le relevé. */
    double pending() {
        try {
            return reviews.pendingCount();
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }
}

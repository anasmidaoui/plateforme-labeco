package ma.labeco.quote.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.Caller;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteLineRequest;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteRequest;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteUpdate;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteView;
import ma.labeco.quote.infrastructure.QuoteRepository;
import ma.labeco.quote.infrastructure.QuoteRepository.NewQuote;
import ma.labeco.quote.infrastructure.QuoteRepository.Pricing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Devis proforma : demandes recues de la boutique (avec ou sans compte),
 * chiffrees et suivies par la console. Un client ne voit que les devis de son
 * laboratoire ; une demande envoyee sans compte n'est visible que de LabEco.
 */
@Service
public class QuoteService {

    private static final Logger log = LoggerFactory.getLogger(QuoteService.class);
    private static final ZoneId MOROCCO = ZoneId.of("Africa/Casablanca");
    static final BigDecimal VAT_RATE = new BigDecimal("0.20");

    /** Au plus 5 demandes par adresse et par heure : assez pour un acheteur, pas pour un robot. */
    static final int MAX_PER_WINDOW = 5;
    static final Duration WINDOW = Duration.ofHours(1);

    /** Validite par defaut d'un devis envoye. */
    static final int DEFAULT_VALIDITY_DAYS = 30;

    /** Statuts qui supposent un devis chiffre. */
    private static final Set<String> PRICED = Set.of("envoyee", "en-negociation", "acceptee");

    private final QuoteRepository quotes;
    private final Clock clock;

    public QuoteService(QuoteRepository quotes, Clock clock) {
        this.quotes = quotes;
        this.clock = clock;
    }

    /** @param caller null pour un visiteur sans compte */
    @Transactional
    public QuoteView submit(QuoteRequest request, Caller caller) {
        LocalDate today = today();
        if (request.website() != null && !request.website().isBlank()) {
            // Robot : meme reponse qu'un envoi reussi, rien n'est enregistre.
            log.info("Demande de devis ignoree (champ piege rempli)");
            return new QuoteView("0", "DEV-%d-0000".formatted(today.getYear()), today.toString(), null, "brouillon",
                    request.company(), List.of(), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    request.contactName(), request.email(), null, null, null, null, null, null, null, false,
                    clock.instant().toString(), null);
        }
        String email = request.email().trim();
        if (quotes.countSince(email, clock.instant().minus(WINDOW)) >= MAX_PER_WINDOW) {
            throw new BusinessException("TOO_MANY_QUOTES",
                    "Vous avez déjà envoyé plusieurs demandes : nous les traitons, merci de patienter un peu.");
        }
        List<QuoteLineRequest> lines = request.lines() == null ? List.of() : request.lines();
        if (lines.isEmpty() && blankToNull(request.comment()) == null) {
            throw new BusinessException("EMPTY_QUOTE",
                    "Ajoutez au moins une référence, ou décrivez votre besoin dans les précisions.");
        }
        Long organization = caller != null && !caller.admin() ? caller.organizationId() : null;
        long id = quotes.insert(new NewQuote(
                quotes.nextReference(today.getYear()),
                organization,
                request.company().trim(),
                blankToNull(request.ice()),
                request.contactName().trim(),
                email,
                blankToNull(request.phone()),
                blankToNull(request.laboratoryType()),
                blankToNull(request.deliveryCity()),
                request.deadline(),
                blankToNull(request.budget()),
                blankToNull(request.comment()),
                request.needsTechnicalVisit(),
                lines));
        QuoteView saved = quotes.find(id, today).orElseThrow();
        log.info("Demande de devis {} enregistree{}", saved.reference(), organization == null ? " (visiteur)" : "");
        return saved;
    }

    /** L'administration voit tout ; un client, les devis de son laboratoire. */
    public List<QuoteView> list(Caller caller) {
        return quotes.list(caller.admin() ? null : caller.organizationId(), today());
    }

    /**
     * Statut et chiffrage par la console. Envoyer un devis exige un montant ;
     * la date d'envoi (delai d'emission) et la validite se posent a ce moment.
     */
    @Transactional
    public QuoteView update(long id, QuoteUpdate change) {
        Pricing pricing = change.amountHt() == null ? null : price(change.amountHt(), change.discountPct());
        BigDecimal subtotal = pricing != null ? pricing.subtotalHt() : quotes.subtotal(id);
        if (PRICED.contains(change.status()) && subtotal.signum() <= 0) {
            throw new BusinessException("QUOTE_NOT_PRICED", "Indiquez le montant HT du devis avant de l'envoyer.");
        }
        boolean issuing = PRICED.contains(change.status());
        LocalDate validUntil = change.validUntil() != null ? change.validUntil()
                : issuing ? today().plusDays(DEFAULT_VALIDITY_DAYS) : null;
        if (!quotes.update(id, change.status(), pricing, validUntil, issuing)) {
            throw new BusinessException("QUOTE_NOT_FOUND", "Devis introuvable : " + id);
        }
        return quotes.find(id, today()).orElseThrow();
    }

    /** Remise sur le montant HT, puis TVA 20 % sur le net. */
    static Pricing price(BigDecimal amountHt, BigDecimal discountPct) {
        BigDecimal subtotal = amountHt.setScale(2, RoundingMode.HALF_UP);
        BigDecimal pct = discountPct == null ? BigDecimal.ZERO : discountPct.setScale(2, RoundingMode.HALF_UP);
        BigDecimal discount = subtotal.multiply(pct).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        BigDecimal total = subtotal.subtract(discount);
        BigDecimal vat = total.multiply(VAT_RATE).setScale(2, RoundingMode.HALF_UP);
        return new Pricing(subtotal, pct, discount, total, vat, total.add(vat));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(MOROCCO));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

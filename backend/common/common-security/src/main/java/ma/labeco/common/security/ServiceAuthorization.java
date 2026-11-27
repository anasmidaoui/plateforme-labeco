package ma.labeco.common.security;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Autorisation d'un appel entre microservices, sur une route réservée aux
 * services :
 * {@code auth.requestMatchers(...).access(ServiceAuthorization.require(ServicePermission.PRICING_READ))}.
 *
 * <p>Ne juge qu'un jeton déjà vérifié par Spring Security — signature, émetteur,
 * expiration et audience ({@link JwtKeys#validator}) : l'authentification doit
 * être un {@link JwtAuthenticationToken}. Un nom de service lu ailleurs (en-tête,
 * corps de la requête) n'est jamais pris en compte.
 *
 * <p>Quatre conditions, toutes exigées :
 * <ol>
 *   <li>rôle : l'autorité ROLE_SERVICE, issue du claim role « service » par
 *       {@link JwtKeys#roleAuthorities()}, comme pour hasRole("SERVICE") ;</li>
 *   <li>destinataire : l'audience du jeton nomme le service qui détient la permission ;</li>
 *   <li>identité : le sujet (sub) figure parmi les appelants de la permission ;</li>
 *   <li>permission : le claim scope la contient.</li>
 * </ol>
 * Sans jeton, Spring répond 401 ; avec un jeton valide qui manque l'une de ces
 * conditions, 403.
 */
public final class ServiceAuthorization implements AuthorizationManager<RequestAuthorizationContext> {

    private static final Logger log = LoggerFactory.getLogger(ServiceAuthorization.class);

    /** Autorité d'un jeton de service : role « service » -> ROLE_SERVICE (JwtKeys.roleAuthorities). */
    static final String SERVICE_AUTHORITY = "ROLE_" + JwtKeys.SERVICE_ROLE.toUpperCase(Locale.ROOT);

    /** Motif d'une décision, pour le journal d'audit et les tests. */
    public enum Reason {
        GRANTED,
        /** Aucun jeton : Spring répondra 401. */
        NOT_AUTHENTICATED,
        /** Authentifié autrement que par un jeton JWT vérifié. */
        NOT_A_VERIFIED_JWT,
        /** Jeton de session (client, administrateur) : pas un microservice. */
        NOT_A_SERVICE,
        /** Jeton destiné à un autre service, ou sans destinataire. */
        WRONG_AUDIENCE,
        /** Service inconnu, ou que la matrice n'autorise pas pour cette permission. */
        CALLER_NOT_ALLOWED,
        /** Le claim scope ne contient pas la permission exigée. */
        MISSING_PERMISSION
    }

    /** Décision de Spring Security, avec son motif. */
    public static final class Decision extends AuthorizationDecision {

        private final Reason reason;

        private Decision(Reason reason) {
            super(reason == Reason.GRANTED);
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }

        @Override
        public String toString() {
            return "ServiceAuthorization.Decision[granted=" + isGranted() + ", reason=" + reason + "]";
        }
    }

    private final ServicePermission permission;

    private ServiceAuthorization(ServicePermission permission) {
        this.permission = permission;
    }

    /** Exige cette permission, présentée par l'un de ses appelants autorisés, à son destinataire. */
    public static ServiceAuthorization require(ServicePermission permission) {
        if (permission == null) {
            throw new IllegalArgumentException("Permission exigee absente.");
        }
        return new ServiceAuthorization(permission);
    }

    public ServicePermission permission() {
        return permission;
    }

    /** Appelée par le filtre d'autorisation de Spring Security (6.4 et suivantes). */
    @Override
    public Decision authorize(Supplier<Authentication> authentication, RequestAuthorizationContext context) {
        Authentication current = authentication.get();
        Decision decision = decide(current);
        if (!decision.isGranted() && decision.reason() != Reason.NOT_AUTHENTICATED) {
            // Audit : qui a tenté quoi. Le sujet vient d'un jeton vérifié ; le jeton lui-même n'est jamais écrit.
            log.warn("Appel de service refuse : sujet={}, permission={}, motif={}",
                    subjectOf(current), permission.name(), decision.reason());
        }
        return decision;
    }

    /** Ancienne entrée de Spring Security, encore abstraite en 6.5 : même décision. */
    @Deprecated
    @Override
    public Decision check(Supplier<Authentication> authentication, RequestAuthorizationContext context) {
        return authorize(authentication, context);
    }

    /** La décision seule, sans journal. */
    public Decision decide(Authentication authentication) {
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken
                || !authentication.isAuthenticated()) {
            return new Decision(Reason.NOT_AUTHENTICATED);
        }
        if (!(authentication instanceof JwtAuthenticationToken verified)) {
            return new Decision(Reason.NOT_A_VERIFIED_JWT);
        }
        Jwt jwt = verified.getToken();
        if (!hasAuthority(authentication, SERVICE_AUTHORITY)) {
            return new Decision(Reason.NOT_A_SERVICE);
        }
        List<String> audience = jwt.getAudience();
        if (audience == null || !audience.contains(permission.audience())) {
            return new Decision(Reason.WRONG_AUDIENCE);
        }
        if (!permission.isGrantedTo(jwt.getSubject())) {
            return new Decision(Reason.CALLER_NOT_ALLOWED);
        }
        if (!JwtKeys.permissions(jwt).contains(permission.name())) {
            return new Decision(Reason.MISSING_PERMISSION);
        }
        return new Decision(Reason.GRANTED);
    }

    private static boolean hasAuthority(Authentication authentication, String authority) {
        for (GrantedAuthority granted : authentication.getAuthorities()) {
            if (authority.equals(granted.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    private static String subjectOf(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken verified) {
            return verified.getToken().getSubject();
        }
        return authentication == null ? null : authentication.getClass().getSimpleName();
    }
}

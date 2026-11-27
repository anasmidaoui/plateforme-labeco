package ma.labeco.identity.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import ma.labeco.identity.api.dto.MfaDtos.ChallengeRequest;
import ma.labeco.identity.api.dto.MfaDtos.CodeRequest;
import ma.labeco.identity.api.dto.MfaDtos.EnrollmentConfirmRequest;
import ma.labeco.identity.api.dto.MfaDtos.EnrollmentView;
import ma.labeco.identity.api.dto.MfaDtos.MfaSessionView;
import ma.labeco.identity.api.dto.MfaDtos.MfaStatusView;
import ma.labeco.identity.api.dto.MfaDtos.ReauthRequest;
import ma.labeco.identity.api.dto.MfaDtos.RecoveryCodesView;
import ma.labeco.identity.api.dto.MfaDtos.VerifyRequest;
import ma.labeco.identity.mfa.MfaService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * MFA (TOTP) des administrateurs.
 *
 * <p>Sans session (l'étape MFA, jeton opaque, en tient lieu) :
 * <ul>
 *   <li>POST /api/auth/mfa/verify — code de l'application ou code de récupération ;</li>
 *   <li>POST /api/auth/mfa/enrollment — première configuration : QR code ;</li>
 *   <li>POST /api/auth/mfa/enrollment/confirm — premier code, codes de récupération.</li>
 * </ul>
 * Avec une session d'administrateur (MFA prouvé, voir SecurityConfig) :
 * <ul>
 *   <li>GET /api/auth/mfa — état et journal de sécurité ;</li>
 *   <li>POST /api/auth/mfa/recovery-codes — nouvelle série (mot de passe + facteur) ;</li>
 *   <li>POST /api/auth/mfa/device, /device/confirm — remplacer l'appareil (mot de passe + facteur).</li>
 * </ul>
 * Aucune route ne désactive le MFA. Réponses jamais mises en cache
 * (Cache-Control: no-store, en-têtes par défaut de Spring Security).
 */
@RestController
@RequestMapping("/api/auth/mfa")
public class MfaController {

    private final MfaService mfa;

    public MfaController(MfaService mfa) {
        this.mfa = mfa;
    }

    @PostMapping("/verify")
    public MfaSessionView verify(@Valid @RequestBody VerifyRequest request, HttpServletRequest http) {
        return mfa.verify(request.challenge(), request.code(), request.recoveryCode(), http.getRemoteAddr());
    }

    @PostMapping("/enrollment")
    public EnrollmentView startEnrollment(@Valid @RequestBody ChallengeRequest request, HttpServletRequest http) {
        return mfa.startEnrollment(request.challenge(), http.getRemoteAddr());
    }

    @PostMapping("/enrollment/confirm")
    public MfaSessionView confirmEnrollment(@Valid @RequestBody EnrollmentConfirmRequest request,
                                            HttpServletRequest http) {
        return mfa.confirmEnrollment(request.challenge(), request.code(), http.getRemoteAddr());
    }

    @GetMapping
    public MfaStatusView status(@AuthenticationPrincipal Jwt jwt) {
        return mfa.status(subject(jwt));
    }

    @PostMapping("/recovery-codes")
    public RecoveryCodesView regenerateRecoveryCodes(@AuthenticationPrincipal Jwt jwt,
                                                     @Valid @RequestBody ReauthRequest request,
                                                     HttpServletRequest http) {
        return mfa.regenerateRecoveryCodes(subject(jwt), request, http.getRemoteAddr());
    }

    @PostMapping("/device")
    public EnrollmentView startDeviceReplacement(@AuthenticationPrincipal Jwt jwt,
                                                 @Valid @RequestBody ReauthRequest request,
                                                 HttpServletRequest http) {
        return mfa.startDeviceReplacement(subject(jwt), request, http.getRemoteAddr());
    }

    @PostMapping("/device/confirm")
    public MfaStatusView confirmDeviceReplacement(@AuthenticationPrincipal Jwt jwt,
                                                 @Valid @RequestBody CodeRequest request,
                                                 HttpServletRequest http) {
        return mfa.confirmDeviceReplacement(subject(jwt), request.code(), http.getRemoteAddr());
    }

    static UUID subject(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}

package ma.labeco.identity.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.api.dto.MfaDtos.AdminAccountView;
import ma.labeco.identity.api.dto.MfaDtos.ExceptionalResetRequest;
import ma.labeco.identity.mfa.AdminSecurityService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrateurs et leur MFA, pour la console (relayé par nginx sur la
 * console seulement, /api/identity/admin ; ROLE_ADMIN avec MFA exigé).
 */
@RestController
@RequestMapping("/api/identity/admin/admins")
public class AdminSecurityController {

    private final AdminSecurityService security;

    public AdminSecurityController(AdminSecurityService security) {
        this.security = security;
    }

    @GetMapping
    public List<AdminAccountView> admins() {
        return security.admins();
    }

    /** Réinitialisation exceptionnelle du MFA d'un AUTRE administrateur (réauthentification, motif, journal). */
    @PostMapping("/{id}/mfa-reset")
    public AdminAccountView exceptionalReset(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
                                             @Valid @RequestBody ExceptionalResetRequest request,
                                             HttpServletRequest http) {
        UUID target;
        try {
            target = UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new BusinessException("ADMIN_NOT_FOUND", "Administrateur introuvable.");
        }
        return security.exceptionalReset(MfaController.subject(jwt), target, request, http.getRemoteAddr());
    }
}

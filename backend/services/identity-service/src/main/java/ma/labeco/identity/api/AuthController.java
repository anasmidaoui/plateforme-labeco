package ma.labeco.identity.api;

import jakarta.validation.Valid;
import ma.labeco.identity.api.dto.AuthDtos.LoginRequest;
import ma.labeco.identity.api.dto.AuthDtos.PasswordResetConfirm;
import ma.labeco.identity.api.dto.AuthDtos.PasswordResetRequest;
import ma.labeco.identity.api.dto.AuthDtos.RegisterRequest;
import ma.labeco.identity.api.dto.AuthDtos.SessionView;
import ma.labeco.identity.api.dto.AuthDtos.UserView;
import ma.labeco.identity.api.dto.MfaDtos.LoginResponse;
import ma.labeco.identity.application.AuthService;
import ma.labeco.identity.domain.LoginSpace;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Inscription, connexion et profil. Seul /me exige un jeton (voir SecurityConfig). */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public SessionView register(@Valid @RequestBody RegisterRequest request) {
        return auth.register(request);
    }

    /**
     * Un client recoit sa session ; un administrateur, une etape MFA sans
     * session (champ mfa), a terminer par /api/auth/mfa/verify ou /enrollment.
     */
    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return auth.login(request.email(), request.password(), LoginSpace.of(request.space()));
    }

    @GetMapping("/me")
    public UserView me(@AuthenticationPrincipal Jwt jwt) {
        return auth.profile(jwt.getSubject());
    }

    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
        auth.requestPasswordReset(request.email());
    }

    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody PasswordResetConfirm request) {
        auth.resetPassword(request.token(), request.password());
    }
}

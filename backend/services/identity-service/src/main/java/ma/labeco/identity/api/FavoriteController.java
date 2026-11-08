package ma.labeco.identity.api;

import jakarta.validation.constraints.Positive;
import java.util.List;
import ma.labeco.identity.application.FavoriteService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Favoris de l'utilisateur connecte, sous /api/auth/me comme ses sites.
 * Ajouter et retirer sont idempotents : un double clic ne casse rien.
 */
@RestController
@RequestMapping("/api/auth/me/favorites")
public class FavoriteController {

    private final FavoriteService favorites;

    public FavoriteController(FavoriteService favorites) {
        this.favorites = favorites;
    }

    /** @return identifiants de carte produit, derniers ajouts d'abord */
    @GetMapping
    public List<String> list(@AuthenticationPrincipal Jwt jwt) {
        return favorites.list(jwt.getSubject());
    }

    @PutMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long productId) {
        favorites.add(jwt.getSubject(), productId);
    }

    @DeleteMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long productId) {
        favorites.remove(jwt.getSubject(), productId);
    }
}

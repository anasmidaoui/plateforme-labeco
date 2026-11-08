package ma.labeco.identity.api;

import jakarta.validation.Valid;
import java.util.List;
import ma.labeco.identity.api.dto.SiteDtos.SiteRequest;
import ma.labeco.identity.api.dto.SiteDtos.SiteView;
import ma.labeco.identity.application.SiteService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sites de livraison du laboratoire connecte, sous /api/auth/me : nginx
 * relaie deja /api/auth a identity-service, sur la boutique comme en
 * developpement. Jeton exige (voir SecurityConfig).
 */
@RestController
@RequestMapping("/api/auth/me/sites")
public class SiteController {

    private final SiteService sites;

    public SiteController(SiteService sites) {
        this.sites = sites;
    }

    @GetMapping
    public List<SiteView> list(@AuthenticationPrincipal Jwt jwt) {
        return sites.list(jwt.getSubject());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SiteView create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SiteRequest request) {
        return sites.create(jwt.getSubject(), request);
    }

    @PutMapping("/{id}")
    public SiteView update(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                           @Valid @RequestBody SiteRequest request) {
        return sites.update(jwt.getSubject(), id, request);
    }

    /** @return tous les sites, le nouveau site principal en tete */
    @PutMapping("/{id}/main")
    public List<SiteView> setMain(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return sites.setMain(jwt.getSubject(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        sites.delete(jwt.getSubject(), id);
    }
}

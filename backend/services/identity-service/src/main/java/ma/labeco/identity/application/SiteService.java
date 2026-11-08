package ma.labeco.identity.application;

import java.util.List;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.api.dto.SiteDtos.SiteRequest;
import ma.labeco.identity.api.dto.SiteDtos.SiteView;
import ma.labeco.identity.infrastructure.SiteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Sites de livraison du laboratoire de l'utilisateur connecte. */
@Service
public class SiteService {

    /** Assez pour un groupe multi-sites, pas assez pour encombrer la page de commande. */
    static final int MAX_SITES = 20;

    private final SiteRepository sites;
    private final CurrentClient current;

    public SiteService(SiteRepository sites, CurrentClient current) {
        this.sites = sites;
        this.current = current;
    }

    public List<SiteView> list(String subject) {
        return sites.list(organizationOf(subject));
    }

    @Transactional
    public SiteView create(String subject, SiteRequest request) {
        long organization = organizationOf(subject);
        int count = sites.countActive(organization);
        if (count >= MAX_SITES) {
            throw new BusinessException("TOO_MANY_SITES",
                    "Votre laboratoire a déjà " + MAX_SITES + " sites : supprimez-en un avant d'en ajouter.");
        }
        // Le premier site devient le site principal.
        long id = sites.create(organization, clean(request), count == 0);
        return sites.find(organization, id).orElseThrow();
    }

    @Transactional
    public SiteView update(String subject, long siteId, SiteRequest request) {
        long organization = organizationOf(subject);
        if (!sites.update(organization, siteId, clean(request))) {
            throw notFound();
        }
        return sites.find(organization, siteId).orElseThrow();
    }

    /** @return tous les sites, le nouveau site principal en tete */
    @Transactional
    public List<SiteView> setMain(String subject, long siteId) {
        long organization = organizationOf(subject);
        sites.find(organization, siteId).orElseThrow(SiteService::notFound);
        sites.setMain(organization, siteId);
        return sites.list(organization);
    }

    @Transactional
    public void delete(String subject, long siteId) {
        long organization = organizationOf(subject);
        SiteView site = sites.find(organization, siteId).orElseThrow(SiteService::notFound);
        if (site.main()) {
            throw new BusinessException("MAIN_SITE",
                    "Le site principal ne peut pas être supprimé : choisissez d'abord un autre site principal.");
        }
        sites.deactivate(organization, siteId);
    }

    private long organizationOf(String subject) {
        return current.of(subject).organizationId();
    }

    private static SiteRequest clean(SiteRequest r) {
        return new SiteRequest(r.label().trim(), blankToNull(r.contactName()), blankToNull(r.phone()),
                r.address().trim(), r.city().trim(), r.postalCode().trim());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static BusinessException notFound() {
        return new BusinessException("SITE_NOT_FOUND", "Ce site n'existe plus : actualisez la page.");
    }
}

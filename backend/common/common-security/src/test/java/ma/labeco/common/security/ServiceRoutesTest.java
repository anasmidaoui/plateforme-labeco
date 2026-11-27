package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ma.labeco.common.security.ServiceRoutes.Route;
import org.junit.jupiter.api.Test;

/** Routes réservées aux services : chemins acceptés et service destinataire commun. */
class ServiceRoutesTest {

    @Test
    void unCheminExactOuUnEspaceEnDoubleEtoileSontAcceptes() {
        assertThat(new Route("/api/pricing/prices", ServicePermission.PRICING_READ).path())
                .isEqualTo("/api/pricing/prices");
        assertThat(new Route("/api/inventory/internal/**", ServicePermission.INVENTORY_RESERVE).path())
                .isEqualTo("/api/inventory/internal/**");
    }

    @Test
    void lesAutresJokersEtLesCheminsTropLargesSontRefuses() {
        for (String path : new String[] {null, "", "/", "/**", "api/x", "/api/*/prices", "/api/x/", "/api/**/x",
                "/api/x/*"}) {
            assertThatThrownBy(() -> new Route(path, ServicePermission.PRICING_READ))
                    .as(String.valueOf(path))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new Route("/api/pricing/prices", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lesRoutesDUneChaineVisentUnSeulService() {
        assertThat(ServiceRoutes.audienceOf(
                new Route("/api/inventory/availability", ServicePermission.INVENTORY_READ),
                new Route("/api/inventory/internal/**", ServicePermission.INVENTORY_RESERVE)))
                .isEqualTo(ServiceNames.INVENTORY);
        assertThatThrownBy(() -> ServiceRoutes.audienceOf(
                new Route("/api/pricing/prices", ServicePermission.PRICING_READ),
                new Route("/api/inventory/internal/**", ServicePermission.INVENTORY_RESERVE)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

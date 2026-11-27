package ma.labeco.billing.infrastructure.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.FakeIdentity;
import ma.labeco.common.security.FakeIdentity.Reply;
import ma.labeco.common.security.FakeIdentity.Request;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.TokenFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/**
 * Relais billing -> order : la session RS256 de l'administrateur est transmise
 * telle quelle à order-service (simulé par un vrai serveur HTTP local), jamais
 * remplacée par un jeton de service. order-service la vérifie ensuite comme
 * toute session (OrderSecurityTest, extrait de facturation).
 */
class OrderRelayTest {

    private FakeIdentity order;

    @AfterEach
    void stop() {
        if (order != null) {
            order.close();
        }
    }

    @Test
    void laSessionDeLAdministrateurEstRelayeeTelleQuelleAOrderService() throws Exception {
        order = FakeIdentity.start();
        // Commande absente : seule compte ici la requête reçue par order-service.
        order.respond(request -> Reply.json(404, "{}"));
        String admin = TokenFixtures.sign(TokenFixtures.adminClaims());
        OrderHttpAdapter adapter = new OrderHttpAdapter(RestClient.builder().baseUrl(order.url()).build());

        assertThatThrownBy(() -> adapter.orderToInvoice(7L, admin))
                .isInstanceOfSatisfying(BusinessException.class,
                        refused -> assertThat(refused.getCode()).isEqualTo("ORDER_NOT_FOUND"));

        Request received = order.requests().get(0);
        assertThat(received.path()).isEqualTo("/api/orders/7/billing");
        assertThat(received.authorization()).isEqualTo("Bearer " + admin);
        // Ce qui arrive chez order-service est une session d'administrateur, vérifiable comme telle.
        assertThat(TokenFixtures.publicKeys().sessions().decode(admin).getClaimAsString(JwtKeys.ROLE_CLAIM))
                .isEqualTo("admin");
    }
}

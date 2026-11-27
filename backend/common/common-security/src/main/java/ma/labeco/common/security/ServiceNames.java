package ma.labeco.common.security;

/**
 * Identités des microservices, telles que les porte un jeton de service : le
 * sujet (sub) nomme l'appelant, l'audience (aud) le destinataire. Ce sont les
 * valeurs de spring.application.name de chaque service.
 */
public final class ServiceNames {

    public static final String CATALOG = "catalog-service";
    public static final String PRICING = "pricing-service";
    public static final String INVENTORY = "inventory-service";
    public static final String ORDER = "order-service";

    private ServiceNames() {
    }
}

# =============================================================================
# LabEco — inventory-service
#
# Le contexte de construction est backend/ et non ce dossier : le projet est un
# multi-modules Maven, la compilation a besoin du POM parent et des modules
# common/. Voir docker-compose.yml.
# =============================================================================

# --- Étape 1 : compilation ---------------------------------------------------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# Une coupure réseau pendant un téléchargement est retentée au lieu de faire
# échouer le build, même une fois la requête envoyée (Maven 3.9 lit MAVEN_ARGS).
ENV MAVEN_ARGS="-Daether.connector.http.retryHandler.count=5 -Daether.connector.http.retryHandler.requestSentEnabled=true"

# Les POM d'abord : tant qu'aucune dépendance ne change, cette couche et le
# téléchargement du dépôt Maven restent en cache.
COPY pom.xml .
COPY common/common-core/pom.xml         common/common-core/
COPY common/common-security/pom.xml     common/common-security/
COPY common/common-events/pom.xml       common/common-events/
COPY services/identity-service/pom.xml  services/identity-service/
COPY services/catalog-service/pom.xml   services/catalog-service/
COPY services/pricing-service/pom.xml   services/pricing-service/
COPY services/inventory-service/pom.xml services/inventory-service/
COPY services/cart-service/pom.xml      services/cart-service/
COPY services/order-service/pom.xml     services/order-service/
COPY services/quote-service/pom.xml     services/quote-service/
COPY services/billing-service/pom.xml   services/billing-service/
# Dépôt Maven local dans un cache BuildKit, partagé par tous les services et
# gardé d'un build à l'autre : chaque dépendance n'est téléchargée qu'une fois
# par serveur, même quand une couche est reconstruite. « locked » : deux builds
# en parallèle n'écrivent jamais en même temps dans le dépôt.
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -B -q -pl services/inventory-service -am dependency:go-offline -DskipTests

COPY common   common
COPY services services

# -am construit aussi les modules common dont ce service dépend, et rien d'autre.
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -B -q -pl services/inventory-service -am package -DskipTests \
 && cp services/inventory-service/target/inventory-service-*.jar /build/app.jar

# --- Étape 2 : exécution -----------------------------------------------------
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

# Jamais en root : une faille dans l'application ne donne alors pas la main
# sur le conteneur.
RUN addgroup -S labeco && adduser -S labeco -G labeco
USER labeco

COPY --from=build --chown=labeco:labeco /build/app.jar app.jar

EXPOSE 8084

# MaxRAMPercentage plutôt qu'un -Xmx fixe : la JVM suit la limite mémoire
# imposée au conteneur au lieu de l'ignorer.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC"

HEALTHCHECK --interval=15s --timeout=3s --start-period=45s --retries=5 \
  CMD wget -qO- http://127.0.0.1:9084/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]

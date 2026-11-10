import { ApplicationConfig, inject, provideAppInitializer, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideRouter, withInMemoryScrolling } from '@angular/router';

import { routes } from './app.routes';
import { AssistantApi, HttpAssistantApi } from '../core/api/assistant-api';
import { AuthApi, HttpAuthApi } from '../core/api/auth-api';
import { CartApi, HttpCartApi } from '../core/api/cart-api';
import { CatalogApi, HttpCatalogApi } from '../core/api/catalog-api';
import { CommerceApi, HttpCommerceApi } from '../core/api/commerce-api';
import { FavoritesApi, HttpFavoritesApi } from '../core/api/favorites-api';
import { HttpSearchApi, SearchApi } from '../core/api/search-api';
import { authInterceptor } from '../core/interceptors/auth-interceptor';
import { AuthService } from '../core/services/auth-service';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // Un compte supprimé ou désactivé depuis la console perd sa session ici.
    provideAppInitializer(() => inject(AuthService).watchSession()),
    provideRouter(
      routes,
      // Retour en haut de page à chaque navigation, ancres respectées.
      withInMemoryScrolling({ scrollPositionRestoration: 'top', anchorScrolling: 'enabled' }),
    ),
    provideHttpClient(withInterceptors([authInterceptor])),

    // Point de bascule mock → API réelle : chaque frontière a son implémentation.
    // Catalogue servi par catalog-service, commandes par order-service, comptes
    // par identity-service. Les devis restent simulés tant que quote-service
    // n'expose pas d'API.
    { provide: CatalogApi, useClass: HttpCatalogApi },
    { provide: CommerceApi, useClass: HttpCommerceApi },
    { provide: AuthApi, useClass: HttpAuthApi },
    // Panier conservé par cart-service (Redis), invité ou rattaché au compte.
    { provide: CartApi, useClass: HttpCartApi },
    // Favoris du client connecté, conservés par identity-service.
    { provide: FavoritesApi, useClass: HttpFavoritesApi },
    // Factures (BillingApi), page Contact (ContactApi) et édition du catalogue
    // (AdminCatalogApi) ne servent qu'à des pages chargées à la demande : leur
    // implémentation HTTP est déclarée avec elles, hors du chargement initial.
    // Recherche classée, filtrée et paginée par catalog-service.
    { provide: SearchApi, useClass: HttpSearchApi },
    // Assistant adossé à Gemini ; sans clé d'API côté serveur, le front
    // retombe de lui-même sur ses réponses locales.
    { provide: AssistantApi, useClass: HttpAssistantApi },
  ],
};

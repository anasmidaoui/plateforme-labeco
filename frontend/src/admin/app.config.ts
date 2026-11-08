import { ApplicationConfig, inject, provideAppInitializer, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideRouter, withInMemoryScrolling } from '@angular/router';

import { AuthApi, HttpAuthApi } from '../core/api/auth-api';
import { CatalogApi, HttpCatalogApi } from '../core/api/catalog-api';
import { CommerceApi, HttpCommerceApi } from '../core/api/commerce-api';
import { authInterceptor } from '../core/interceptors/auth-interceptor';
import { AUTH_SPACE, AuthService } from '../core/services/auth-service';
import { AdminCatalogApi, HttpAdminCatalogApi } from './api/admin-catalog-api';
import { AdminClientsApi, HttpAdminClientsApi } from './api/admin-clients-api';
import { routes } from './app.routes';

/**
 * Console d'administration. Mêmes services backend que la boutique, mais un
 * site distinct : sa session (admin uniquement, plus courte) n'est jamais
 * stockée par la boutique.
 */
export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // Un compte supprimé ou désactivé perd sa session, ici comme sur la boutique.
    provideAppInitializer(() => inject(AuthService).watchSession()),
    provideRouter(routes, withInMemoryScrolling({ scrollPositionRestoration: 'top', anchorScrolling: 'enabled' })),
    provideHttpClient(withInterceptors([authInterceptor])),

    // Ce site n'ouvre de session qu'aux administrateurs (identity-service le vérifie aussi).
    { provide: AUTH_SPACE, useValue: 'console' },
    { provide: AuthApi, useClass: HttpAuthApi },
    { provide: CatalogApi, useClass: HttpCatalogApi },
    { provide: CommerceApi, useClass: HttpCommerceApi },
    // Édition du catalogue : fiche (catalog-service), prix (pricing-service), stock (inventory-service).
    { provide: AdminCatalogApi, useClass: HttpAdminCatalogApi },
    // Comptes clients : désactiver, réactiver, supprimer (identity-service).
    { provide: AdminClientsApi, useClass: HttpAdminClientsApi },
    // Factures (BillingApi) et messages (ContactApi) : implémentations HTTP par défaut.
  ],
};

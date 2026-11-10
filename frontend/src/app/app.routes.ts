import { Routes } from '@angular/router';

import { DOCUMENT, inject } from '@angular/core';

import { SITES } from '../core/data/sites';
import { authGuard } from '../core/guards/auth-guard';
import { ShopLayout } from './layout/shop-layout';

/** Une seule mise en page pour les pages d'information, le contenu vient de core/data/info-pages.ts. */
const infoPage = () => import('./features/info/info-page').then((m) => m.InfoPage);

export const routes: Routes = [
  {
    path: '',
    component: ShopLayout,
    children: [
      {
        path: '',
        title: 'LabEco Maroc | Matériel & Consommables de Laboratoire',
        loadComponent: () => import('./features/home/home-page').then((m) => m.HomePage),
      },
      {
        path: 'divisions',
        title: 'Divisions du catalogue | LabEco Maroc',
        loadComponent: () =>
          import('./features/divisions/divisions-page').then((m) => m.DivisionsPage),
      },
      {
        path: 'catalogue',
        title: 'Catalogue produits | LabEco Maroc',
        loadComponent: () => import('./features/catalog/catalog-page').then((m) => m.CatalogPage),
      },
      {
        path: 'recherche',
        title: 'Résultats de recherche | LabEco Maroc',
        loadComponent: () => import('./features/search/search-page').then((m) => m.SearchPage),
      },
      {
        path: 'produit/:slug',
        title: 'Fiche produit | LabEco Maroc',
        loadComponent: () => import('./features/product/product-page').then((m) => m.ProductPage),
      },
      {
        path: 'panier',
        title: 'Panier & devis | LabEco Maroc',
        // Un visiteur ne fait que consulter le catalogue : panier, devis,
        // commande et compte demandent une connexion (voir VisitorGate).
        canActivate: [authGuard],
        loadComponent: () => import('./features/cart/cart-page').then((m) => m.CartPage),
      },
      {
        path: 'devis',
        title: 'Demande de devis B2B | LabEco Maroc',
        canActivate: [authGuard],
        loadComponent: () => import('./features/quote/quote-page').then((m) => m.QuotePage),
      },
      {
        path: 'commande',
        title: 'Commande & checkout B2B | LabEco Maroc',
        // order-service refuse une commande sans compte : on le demande avant
        // la saisie, pas au moment de valider.
        canActivate: [authGuard],
        loadComponent: () => import('./features/checkout/checkout-page').then((m) => m.CheckoutPage),
      },
      {
        path: 'connexion',
        title: 'Connexion espace B2B | LabEco Maroc',
        loadComponent: () => import('./features/auth/login-page').then((m) => m.LoginPage),
      },
      {
        path: 'inscription',
        title: 'Inscription laboratoire pro | LabEco Maroc',
        loadComponent: () => import('./features/auth/register-page').then((m) => m.RegisterPage),
      },
      {
        path: 'mot-de-passe-oublie',
        title: 'Réinitialisation du mot de passe | LabEco Maroc',
        loadComponent: () =>
          import('./features/auth/password-reset-page').then((m) => m.PasswordResetPage),
      },
      {
        // Ouverte depuis le lien de l'e-mail : ?jeton=…
        path: 'mot-de-passe/nouveau',
        title: 'Nouveau mot de passe | LabEco Maroc',
        loadComponent: () =>
          import('./features/auth/new-password-page').then((m) => m.NewPasswordPage),
      },
      {
        path: 'compte',
        title: 'Espace client B2B | LabEco Maroc',
        canActivate: [authGuard],
        loadComponent: () => import('./features/account/account-page').then((m) => m.AccountPage),
      },
      {
        path: 'contact',
        title: 'Assistance & contact | LabEco Maroc',
        loadComponent: () => import('./features/contact/contact-page').then((m) => m.ContactPage),
      },
      {
        path: 'a-propos',
        title: 'À propos | LabEco Maroc',
        data: { page: 'a-propos' },
        loadComponent: infoPage,
      },
      {
        path: 'partenaires',
        title: 'Marques et fabricants distribués | LabEco Maroc',
        data: { page: 'partenaires' },
        loadComponent: infoPage,
      },
      {
        path: 'accreditations',
        title: 'Qualité et accréditations | LabEco Maroc',
        data: { page: 'accreditations' },
        loadComponent: infoPage,
      },
      {
        path: 'depots',
        title: 'Dépôts et livraison | LabEco Maroc',
        data: { page: 'depots' },
        loadComponent: infoPage,
      },
      {
        path: 'recrutement',
        title: 'Recrutement | LabEco Maroc',
        data: { page: 'recrutement' },
        loadComponent: infoPage,
      },
      {
        path: 'mentions-legales',
        title: 'Mentions légales | LabEco Maroc',
        data: { page: 'mentions-legales' },
        loadComponent: infoPage,
      },
      {
        path: 'cgv',
        title: 'Conditions générales de vente B2B | LabEco Maroc',
        data: { page: 'cgv' },
        loadComponent: infoPage,
      },
      {
        path: 'transport-matieres-dangereuses',
        title: 'Transport des matières dangereuses | LabEco Maroc',
        data: { page: 'transport-matieres-dangereuses' },
        loadComponent: infoPage,
      },
      {
        path: 'confidentialite',
        title: 'Politique de confidentialité | LabEco Maroc',
        data: { page: 'confidentialite' },
        loadComponent: infoPage,
      },
    ],
  },
  {
    // Hors de la coquille du site : la facture s'imprime seule.
    path: 'facture/:id',
    title: 'Facture | LabEco Maroc',
    canActivate: [authGuard],
    loadComponent: () => import('../shared/invoice/invoice-page').then((m) => m.InvoicePage),
  },
  {
    // La console est un site à part (src/admin), à sa propre adresse : un
    // ancien lien /admin y renvoie.
    path: 'admin',
    canActivate: [
      () => {
        inject(DOCUMENT).location.assign(SITES.console);
        return false;
      },
    ],
    children: [],
  },
  { path: '**', redirectTo: '' },
];

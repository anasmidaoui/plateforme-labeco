import { Routes } from '@angular/router';

import { adminGuard } from '../core/guards/admin-guard';
import { AdminLayout } from './layout/admin-layout';

/**
 * Console d'administration : un site à part, à sa propre adresse (voir
 * core/data/sites.ts). Tout sauf la connexion exige une session admin.
 */
export const routes: Routes = [
  {
    path: 'connexion',
    title: 'Connexion | Console LabEco',
    loadComponent: () => import('./login/admin-login-page').then((m) => m.AdminLoginPage),
  },
  {
    // Hors de la coquille : la facture s'imprime seule.
    path: 'facture/:id',
    title: 'Facture | Console LabEco',
    canActivate: [adminGuard],
    loadComponent: () => import('../shared/invoice/invoice-page').then((m) => m.InvoicePage),
  },
  {
    path: '',
    component: AdminLayout,
    canActivate: [adminGuard],
    children: [
      {
        path: '',
        title: 'Tableau de bord | Console LabEco',
        loadComponent: () => import('./pages/admin-dashboard-page').then((m) => m.AdminDashboardPage),
      },
      {
        path: 'commandes',
        title: 'Gestion des commandes | Console LabEco',
        loadComponent: () => import('./pages/admin-orders-page').then((m) => m.AdminOrdersPage),
      },
      {
        path: 'factures',
        title: 'Facturation | Console LabEco',
        loadComponent: () => import('./pages/admin-invoices-page').then((m) => m.AdminInvoicesPage),
      },
      {
        path: 'messages',
        title: 'Messages clients | Console LabEco',
        loadComponent: () => import('./pages/admin-messages-page').then((m) => m.AdminMessagesPage),
      },
      {
        // ?type=commande|produit|stock&id=…&variante=… : lien partageable.
        path: 'historique',
        title: 'Historique | Console LabEco',
        loadComponent: () => import('./pages/admin-history-page').then((m) => m.AdminHistoryPage),
      },
      {
        path: 'avis',
        title: 'Avis clients | Console LabEco',
        loadComponent: () => import('./pages/admin-reviews-page').then((m) => m.AdminReviewsPage),
      },
      {
        path: 'catalogue',
        title: 'Gestion du catalogue | Console LabEco',
        loadComponent: () => import('./pages/admin-catalog-page').then((m) => m.AdminCatalogPage),
      },
      {
        path: 'marques',
        title: 'Marques | Console LabEco',
        loadComponent: () => import('./pages/admin-brands-page').then((m) => m.AdminBrandsPage),
      },
      {
        path: 'devis',
        title: 'Devis B2B | Console LabEco',
        loadComponent: () => import('./pages/admin-quotes-page').then((m) => m.AdminQuotesPage),
      },
      {
        path: 'depots',
        title: 'Dépôts | Console LabEco',
        loadComponent: () => import('./pages/admin-warehouses-page').then((m) => m.AdminWarehousesPage),
      },
      {
        path: 'clients',
        title: 'Comptes clients | Console LabEco',
        loadComponent: () => import('./pages/admin-clients-page').then((m) => m.AdminClientsPage),
      },
    ],
  },
  { path: '**', redirectTo: '' },
];

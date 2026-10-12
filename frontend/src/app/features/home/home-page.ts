import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { BRANDS } from '../../../core/data/brands';
import { CatalogService } from '../../../core/services/catalog-service';

interface ServiceCard {
  icon: string;
  title: string;
  kicker: string;
  text: string;
}

@Component({
  selector: 'app-home-page',
  imports: [RouterLink],
  templateUrl: './home-page.html',
})
export class HomePage {
  protected readonly catalog = inject(CatalogService);

  protected readonly services: ServiceCard[] = [
    {
      icon: 'local_shipping',
      title: 'Livraison express 48h',
      kicker: 'RÉSEAU NATIONAL MAROC',
      text: 'Flotte dédiée et partenaires certifiés. Traçabilité complète des expéditions sous carboglace (-80 °C), froid positif (+4 °C) ou sec.',
    },
    {
      icon: 'price_change',
      title: 'Devis B2B sous 2h',
      kicker: 'COTATION DÉGRESSIVE',
      text: 'Traitement prioritaire pour les marchés publics, comptes universitaires et industries avec remises quantitatives immédiates.',
    },
    {
      icon: 'verified_user',
      title: 'FDS & Certificats CoA',
      kicker: 'ACCÈS IMMÉDIAT EN LIGNE',
      text: "Téléchargez vos fiches de données de sécurité (FDS CLP/GHS) et certificats d'analyses spécifiques au numéro de lot reçu.",
    },
    {
      icon: 'support_agent',
      title: 'Support Scientifique',
      kicker: 'INGÉNIEURS CHIMISTES',
      text: "Équipe d'ingénieurs chimistes et métrologues basés à Casablanca et Tanger pour vos protocoles et qualifications d'équipements.",
    },
  ];

  protected readonly institutionalPerks = [
    {
      icon: 'percent',
      title: 'Tarifs négociés',
      text: 'Grilles tarifaires annuelles fixes et remises volumétriques',
    },
    {
      icon: 'receipt_long',
      title: 'Paiement 30 jours',
      text: 'Acceptation des bons de commande administratifs et mandat',
    },
    {
      icon: 'account_tree',
      title: 'Facturation centralisée',
      text: "Portail multi-centres avec gestion des droits d'achat d'équipe",
    },
  ];

  protected readonly brands = BRANDS;
}

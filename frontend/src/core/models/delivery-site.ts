/** Adresse de livraison d'un laboratoire, gérée depuis l'espace client. */
export interface DeliverySite {
  id: string;
  label: string;
  contactName?: string;
  phone?: string;
  address: string;
  city: string;
  postalCode?: string;
  /** Site principal : proposé d'abord à la commande, adresse de facturation par défaut. */
  main: boolean;
}

/** Champs saisis dans le formulaire d'un site. */
export interface DeliverySiteInput {
  label: string;
  contactName: string;
  phone: string;
  address: string;
  city: string;
  postalCode: string;
}

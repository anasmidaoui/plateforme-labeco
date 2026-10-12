/**
 * Identité de l'entreprise, en un seul endroit : factures, page Contact,
 * mentions légales, CGV et pied de page la lisent ici.
 *
 * À COMPLÉTER AVANT LA MISE EN PRODUCTION : chaque valeur `TO_FILL` s'affiche
 * telle quelle (« [à compléter] ») sur le site et sur les factures. Les
 * identifiants légaux (RC, ICE, IF, patente, CNSS) sont obligatoires sur une
 * facture au Maroc ; ils ne peuvent pas être inventés.
 */
export const TO_FILL = '[à compléter]';

export interface Site {
  label: string;
  city: string;
  address: string;
  role: string;
}

export const COMPANY = {
  legalName: 'LabEco Maroc S.A.R.L.',
  tradeName: 'LabEco Maroc',
  legalForm: 'Société à responsabilité limitée',
  capital: TO_FILL,
  headOffice: TO_FILL,

  /** Identifiants légaux (loi 15-95, CGI) : obligatoires sur les factures. */
  rc: TO_FILL,
  ice: TO_FILL,
  taxId: TO_FILL,
  patente: TO_FILL,
  cnss: TO_FILL,

  publicationDirector: TO_FILL,
  host: TO_FILL,

  /** Coordonnées bancaires imprimées sur les factures payables par virement. */
  bank: TO_FILL,
  rib: TO_FILL,

  phone: '+212 5 37 00 11 22',
  phoneHref: 'tel:+212537001122',
  email: 'service-client@labeco.ma',
  privacyEmail: 'donnees-personnelles@labeco.ma',
  /** Horaires du service client, à vérifier. */
  hours: 'Du lundi au vendredi, de 8 h 30 à 18 h',

  /** Entrepôts de la table warehouse d'inventory-service ; adresses complètes à renseigner. */
  sites: [
    {
      label: 'Dépôt central',
      city: 'Casablanca (Tit Mellil)',
      address: TO_FILL,
      role: 'Stock principal, préparation des commandes, chaîne du froid 2–8 °C',
    },
    {
      label: 'Dépôt régional Nord',
      city: 'Tanger',
      address: TO_FILL,
      role: 'Livraisons du Nord et de la zone franche Tanger Med',
    },
  ] satisfies Site[],
} as const;

/** Vrai tant qu'une valeur n'a pas été renseignée : les gabarits la signalent. */
export const isToFill = (value: string): boolean => value === TO_FILL;

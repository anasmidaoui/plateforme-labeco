import { COMPANY, TO_FILL } from './company';

/**
 * Contenu des pages d'information du pied de page.
 *
 * Les textes juridiques (mentions légales, CGV, confidentialité) décrivent le
 * fonctionnement réel du site — prix HT, TVA 20 %, franco à 3 000 DH HT,
 * échéances de billing-service — mais restent des projets : à faire relire
 * par un juriste avant la mise en production, comme les valeurs [à compléter]
 * de company.ts.
 */

export interface InfoSection {
  heading: string;
  paragraphs?: string[];
  items?: string[];
}

export interface InfoLink {
  label: string;
  link: string;
  query?: Record<string, string>;
}

export interface InfoPage {
  slug: string;
  kicker: string;
  title: string;
  intro: string;
  /** Pages juridiques : sommaire, date de mise à jour, mise en page de texte. */
  legal?: boolean;
  updatedAt?: string;
  /** Bloc particulier affiché sous l'introduction. */
  extra?: 'brands' | 'sites';
  sections: InfoSection[];
  related: InfoLink[];
}

const LEGAL_UPDATED = '9 octobre 2026';

export const INFO_PAGES: Record<string, InfoPage> = {
  'a-propos': {
    slug: 'a-propos',
    kicker: 'LabEco Entreprise',
    title: 'À propos de LabEco Maroc',
    intro:
      'LabEco Maroc équipe les laboratoires marocains — analyses médicales, recherche universitaire, hôpitaux, ' +
      'industrie pharmaceutique et agroalimentaire — en matériel, réactifs et consommables, avec un catalogue ' +
      'en ligne tarifé, un stock tenu au Maroc et un interlocuteur technique.',
    sections: [
      {
        heading: 'Un catalogue pensé pour les acheteurs de laboratoire',
        paragraphs: [
          'Le catalogue compte 3 870 familles de produits et plus de 31 000 références, réparties en divisions : ' +
            'consommables, chimie et réactifs, équipements et instruments, mobilier, protection individuelle… ' +
            'Chaque fiche indique le conditionnement, la disponibilité et le barème dégressif.',
          "La recherche accepte une référence, un numéro CAS, un nom de molécule ou d'usage, et tolère les accents " +
            'et les fautes de frappe courantes.',
        ],
      },
      {
        heading: 'Des prix clairs, pensés pour les volumes',
        items: [
          'Prix affichés hors taxes, TVA marocaine de 20 % ajoutée au panier.',
          'Remises de volume automatiques dès 5, 10 et 25 unités, visibles avant de commander.',
          'Livraison offerte dès 3 000 DH HT de commande, 180 DH HT en dessous.',
          'Devis proforma pour les marchés publics, les conventions et les grandes séries.',
        ],
      },
      {
        heading: 'Des modes de règlement adaptés aux établissements',
        items: [
          'Bon de commande administratif, payable à 60 jours.',
          'Compte B2B avec encours autorisé, payable à 30 jours.',
          'Virement bancaire ou carte (CMI), à réception de facture.',
        ],
        paragraphs: [
          "Factures, encours et historique des commandes sont consultables à tout moment dans l'espace client.",
        ],
      },
      {
        heading: 'Un accompagnement technique',
        paragraphs: [
          "Fiches de données de sécurité, certificats d'analyse par lot, conseils de mise en œuvre, étalonnage " +
            'et qualification des équipements (IQ/OQ) : notre équipe technique répond depuis le Maroc.',
        ],
      },
    ],
    related: [
      { label: 'Nos dépôts et la livraison', link: '/depots' },
      { label: 'Marques et fabricants distribués', link: '/partenaires' },
      { label: 'Nous contacter', link: '/contact' },
    ],
  },

  partenaires: {
    slug: 'partenaires',
    kicker: 'LabEco Entreprise',
    title: 'Marques et fabricants distribués',
    intro:
      "Nous distribuons des fabricants reconnus de l'équipement de laboratoire, de la chimie analytique et de la " +
      'protection individuelle. Chaque produit est livré avec la documentation du fabricant.',
    extra: 'brands',
    sections: [
      {
        heading: 'Ce que nous demandons à nos fabricants',
        items: [
          'Une fiche de données de sécurité (FDS) à jour pour tout produit chimique, en français.',
          "Un certificat d'analyse par lot pour les réactifs et les milieux, consultable depuis l'espace client.",
          "Des numéros de lot et des dates de péremption traçables jusqu'à la livraison.",
          'Pour les équipements : notice, déclaration de conformité et disponibilité des pièces détachées.',
        ],
      },
      {
        heading: 'Vous êtes fabricant ?',
        paragraphs: [
          'Pour être référencé dans le catalogue, écrivez-nous en présentant votre gamme, vos certifications et vos ' +
            'conditions de distribution au Maroc.',
        ],
      },
    ],
    related: [
      { label: 'Parcourir le catalogue par division', link: '/divisions' },
      { label: 'Qualité et accréditations', link: '/accreditations' },
      { label: 'Proposer un partenariat', link: '/contact', query: { sujet: 'autre' } },
    ],
  },

  accreditations: {
    slug: 'accreditations',
    kicker: 'Qualité',
    title: 'Qualité et accréditations',
    intro:
      "Deux référentiels encadrent notre activité : ISO 9001 pour l'ensemble du système de management de la " +
      "qualité, ISO/IEC 17025 pour les prestations d'étalonnage.",
    sections: [
      {
        heading: 'ISO 9001:2015 — système de management de la qualité',
        paragraphs: [
          "Le périmètre couvre l'achat, le stockage, la préparation et la livraison des produits, ainsi que le " +
            'service client. Il impose la traçabilité des lots, la maîtrise des conditions de stockage et le ' +
            'traitement documenté des réclamations.',
          `Certificat n° ${TO_FILL}, délivré par ${TO_FILL}.`,
        ],
      },
      {
        heading: "ISO/IEC 17025 — compétence des laboratoires d'étalonnage",
        paragraphs: [
          'Les étalonnages réalisés par notre laboratoire de métrologie (pipettes, balances, thermomètres, ' +
            'centrifugeuses) donnent lieu à un certificat raccordé aux étalons nationaux, avec incertitudes de mesure.',
          `Portée d'accréditation et numéro : ${TO_FILL}.`,
        ],
      },
      {
        heading: 'Ce que cela change pour vous',
        items: [
          "Un certificat d'analyse retrouvable pour chaque lot livré.",
          'Des produits sensibles stockés et transportés en chaîne du froid contrôlée (2–8 °C).',
          "Des certificats d'étalonnage recevables lors de vos propres audits (ISO 15189, BPL, BPF).",
        ],
      },
    ],
    related: [
      {
        label: 'Demander un étalonnage ou une qualification',
        link: '/contact',
        query: { sujet: 'sav' },
      },
      { label: 'Transport des matières dangereuses', link: '/transport-matieres-dangereuses' },
    ],
  },

  depots: {
    slug: 'depots',
    kicker: 'Logistique',
    title: 'Nos dépôts et la livraison',
    intro:
      'Les commandes sont préparées depuis nos dépôts de Casablanca et de Tanger et livrées dans tout le Maroc, ' +
      "avec suivi transporteur dans l'espace client.",
    extra: 'sites',
    sections: [
      {
        heading: 'Délais',
        items: [
          'Produits en stock : expédition sous 24 h ouvrées, livraison en 48 h dans les grandes villes.',
          '« Stock limité » : quantités disponibles affichées sur la fiche, au-delà le délai est confirmé à la commande.',
          '« Sur commande » : délai indiqué sur la fiche produit, confirmé par e-mail à la validation.',
        ],
      },
      {
        heading: 'Frais de port',
        paragraphs: [
          'La livraison est offerte dès 3 000 DH HT de commande (après remises de volume). En dessous, une ' +
            "participation forfaitaire de 180 DH HT s'applique, quel que soit le nombre de colis.",
        ],
      },
      {
        heading: 'Produits sensibles',
        items: [
          'Chaîne du froid 2–8 °C ou carboglace pour les réactifs biologiques et les milieux.',
          "Matières dangereuses expédiées selon l'accord ADR, avec la fiche de données de sécurité.",
          'Équipements lourds livrés sur palette, avec prise de rendez-vous avant déchargement.',
        ],
      },
      {
        heading: 'Suivi',
        paragraphs: [
          "Le numéro de suivi transporteur apparaît dans l'espace client dès l'expédition, avec la date de " +
            "livraison prévue. La facture est émise à l'expédition.",
        ],
      },
    ],
    related: [
      { label: 'Suivre mes commandes', link: '/compte' },
      { label: 'Transport des matières dangereuses', link: '/transport-matieres-dangereuses' },
      { label: 'Conditions générales de vente', link: '/cgv' },
    ],
  },

  recrutement: {
    slug: 'recrutement',
    kicker: 'LabEco Entreprise',
    title: 'Rejoindre LabEco Maroc',
    intro:
      'Nous recrutons des profils scientifiques et techniques qui aiment le terrain : comprendre un protocole, ' +
      'conseiller un laboratoire, mettre en service un équipement.',
    sections: [
      {
        heading: 'Les métiers',
        items: [
          'Ingénieurs technico-commerciaux — chimie analytique, biologie, équipements.',
          "Chimistes et biologistes d'application — support aux clients, rédaction des fiches.",
          'Techniciens de métrologie et de maintenance — étalonnage, qualification IQ/OQ, SAV.',
          'Logistique — préparation, chaîne du froid, expédition de matières dangereuses.',
        ],
      },
      {
        heading: 'Candidater',
        paragraphs: [
          'Envoyez votre candidature depuis la page Contact (objet « Autre demande ») en précisant le métier visé ' +
            'et la ville souhaitée. Nous répondons à chaque candidature.',
        ],
      },
    ],
    related: [{ label: 'Envoyer une candidature', link: '/contact', query: { sujet: 'autre' } }],
  },

  'mentions-legales': {
    slug: 'mentions-legales',
    kicker: 'Informations légales',
    title: 'Mentions légales',
    intro: `Le site est édité par ${COMPANY.legalName}. Les informations ci-dessous identifient l'éditeur et l'hébergeur.`,
    legal: true,
    updatedAt: LEGAL_UPDATED,
    sections: [
      {
        heading: 'Éditeur',
        items: [
          `${COMPANY.legalName}, ${COMPANY.legalForm.toLowerCase()} au capital de ${COMPANY.capital}`,
          `Siège social : ${COMPANY.headOffice}`,
          `Registre du commerce : ${COMPANY.rc}`,
          `Identifiant commun de l'entreprise (ICE) : ${COMPANY.ice}`,
          `Identifiant fiscal : ${COMPANY.taxId} — Patente : ${COMPANY.patente} — CNSS : ${COMPANY.cnss}`,
          `Téléphone : ${COMPANY.phone} — e-mail : ${COMPANY.email}`,
          `Directeur de la publication : ${COMPANY.publicationDirector}`,
        ],
      },
      {
        heading: 'Hébergement',
        paragraphs: [`Le site est hébergé par ${COMPANY.host}.`],
      },
      {
        heading: 'Propriété intellectuelle',
        paragraphs: [
          "La structure du site, ses textes et sa charte graphique appartiennent à l'éditeur. Les marques, logos et " +
            'visuels de produits appartiennent à leurs fabricants respectifs et sont reproduits pour présenter leurs ' +
            'produits. Toute reproduction sans autorisation est interdite.',
        ],
      },
      {
        heading: 'Informations produits',
        paragraphs: [
          'Les caractéristiques techniques proviennent des fabricants. Malgré le soin apporté, une fiche peut ' +
            'contenir une erreur : en cas de doute, la notice, la fiche de données de sécurité et le certificat ' +
            "d'analyse du lot livré font foi.",
        ],
      },
      {
        heading: 'Données personnelles',
        paragraphs: [
          'Le traitement des données des utilisateurs est décrit dans la politique de confidentialité, conformément ' +
            'à la loi n° 09-08.',
        ],
      },
    ],
    related: [
      { label: 'Conditions générales de vente', link: '/cgv' },
      { label: 'Politique de confidentialité', link: '/confidentialite' },
    ],
  },

  cgv: {
    slug: 'cgv',
    kicker: 'Informations légales',
    title: 'Conditions générales de vente B2B',
    intro:
      "Les présentes conditions s'appliquent à toute commande passée sur le site ou sur devis par un " +
      'professionnel : laboratoire, établissement de santé, université, entreprise ou administration.',
    legal: true,
    updatedAt: LEGAL_UPDATED,
    sections: [
      {
        heading: '1. Clientèle professionnelle',
        paragraphs: [
          "Le site est réservé aux professionnels. L'ouverture d'un compte suppose un établissement identifié " +
            "par son ICE. Les dispositions de la loi n° 31-08 propres aux consommateurs ne s'appliquent pas aux " +
            'ventes conclues ici.',
        ],
      },
      {
        heading: '2. Prix',
        items: [
          "Les prix sont exprimés en dirhams hors taxes ; la TVA au taux en vigueur (20 %) s'y ajoute.",
          "Le barème dégressif affiché sur chaque fiche s'applique automatiquement selon la quantité commandée.",
          'Le prix retenu est celui en vigueur au moment de la validation de la commande. Si un prix a changé ' +
            "entre l'ajout au panier et la validation, la commande est refusée et le nouveau prix affiché : le " +
            "client ne paie jamais un prix qu'il n'a pas vu.",
          'Les devis proforma sont valables 30 jours, sauf mention contraire.',
        ],
      },
      {
        heading: '3. Commande',
        paragraphs: [
          "La commande est passée depuis l'espace client, après acceptation des présentes conditions. Elle est " +
            'enregistrée « en attente de validation » puis validée par nos services, qui peuvent la refuser pour ' +
            'un motif légitime (référence retirée, produit réglementé sans justificatif, encours dépassé).',
          "Le suivi de chaque étape — validée, en préparation, expédiée, livrée — est visible dans l'espace client. " +
            "Une commande peut être annulée tant qu'elle n'est pas livrée, sur demande au service client.",
        ],
      },
      {
        heading: '4. Livraison',
        items: [
          'Livraison offerte dès 3 000 DH HT de commande après remises ; 180 DH HT en dessous.',
          'Délais indicatifs : 48 h pour les produits en stock dans les grandes villes.',
          'Les réserves en cas de colis endommagé ou incomplet sont à porter sur le bon du transporteur et à ' +
            'confirmer au service client sous 48 h.',
          "Les matières dangereuses sont transportées selon l'accord ADR, ce qui peut allonger le délai.",
        ],
      },
      {
        heading: '5. Facturation et paiement',
        items: [
          "La facture est émise à l'expédition et mise à disposition dans l'espace client.",
          'Bon de commande administratif : paiement à 60 jours de la date de facture.',
          "Compte B2B : paiement à 30 jours, dans la limite de l'encours autorisé.",
          'Virement ou carte bancaire : paiement à réception de la facture.',
          "Tout retard de paiement entraîne l'application des pénalités prévues par la réglementation sur les " +
            'délais de paiement (loi n° 69-21) et peut suspendre les commandes en cours.',
        ],
      },
      {
        heading: '6. Retours',
        paragraphs: [
          'Un produit non conforme à la commande est repris ou remplacé. Les autres retours sont acceptés sur ' +
            "accord préalable du service client, pour un produit non ouvert, dans son emballage d'origine, sous " +
            '14 jours après livraison. Ne sont ni repris ni échangés : les produits chimiques et biologiques, les ' +
            'produits sous chaîne du froid, les consommables stériles ouverts et les produits fabriqués sur mesure.',
        ],
      },
      {
        heading: '7. Garantie et responsabilité',
        paragraphs: [
          "Les équipements bénéficient de la garantie de leur fabricant. Le client reste responsable de l'usage " +
            'des produits, dans le respect des fiches de données de sécurité et des réglementations applicables à ' +
            'son activité.',
        ],
      },
      {
        heading: '8. Droit applicable',
        paragraphs: [
          "Les présentes conditions sont soumises au droit marocain. À défaut d'accord amiable, tout litige " +
            "relève du tribunal de commerce du siège de l'éditeur.",
        ],
      },
    ],
    related: [
      { label: 'Transport des matières dangereuses', link: '/transport-matieres-dangereuses' },
      { label: 'Mentions légales', link: '/mentions-legales' },
      { label: 'Une question ? Contactez-nous', link: '/contact', query: { sujet: 'commercial' } },
    ],
  },

  'transport-matieres-dangereuses': {
    slug: 'transport-matieres-dangereuses',
    kicker: 'Sécurité',
    title: 'Transport des matières dangereuses',
    intro:
      'Solvants, acides, réactifs toxiques ou comburants : une partie du catalogue relève des marchandises ' +
      'dangereuses. Leur transport obéit à des règles qui protègent vos équipes, nos transporteurs et le public.',
    sections: [
      {
        heading: 'Comment les reconnaître',
        paragraphs: [
          'Les fiches produits concernées portent les pictogrammes de danger du système général harmonisé (SGH) : ' +
            "inflammable, toxique, corrosif, irritant, comburant, dangereux pour l'environnement. La recherche du " +
            'catalogue permet de filtrer sur ces mentions.',
        ],
      },
      {
        heading: 'Comment nous les expédions',
        items: [
          "Emballages homologués, étiquetage et documents de transport conformes à l'accord ADR.",
          'Transporteurs et chauffeurs formés au transport de marchandises dangereuses.',
          'Séparation des matières incompatibles (comburants et inflammables, acides et bases).',
          'Fiche de données de sécurité jointe et consultable en ligne pour chaque produit.',
        ],
      },
      {
        heading: 'Ce que cela implique pour votre commande',
        items: [
          'Un délai qui peut dépasser 48 h : regroupement des expéditions, contraintes de quantité par colis.',
          "Une réception par une personne habilitée, qui vérifie l'intégrité des emballages avant signature.",
          'Certains produits réglementés (précurseurs, produits soumis à autorisation) exigent un justificatif ' +
            'avant validation de la commande.',
        ],
      },
      {
        heading: 'À réception',
        paragraphs: [
          'Stockez les produits selon la section 7 de leur fiche de données de sécurité. En cas de colis ' +
            "endommagé ou de fuite, ne l'ouvrez pas : isolez-le, refusez-le ou signalez-le au transporteur, et " +
            'prévenez immédiatement notre service client.',
        ],
      },
    ],
    related: [
      { label: 'Conditions générales de vente', link: '/cgv' },
      { label: 'Nos dépôts et la livraison', link: '/depots' },
      {
        label: 'Signaler un problème de livraison',
        link: '/contact',
        query: { sujet: 'commande' },
      },
    ],
  },

  confidentialite: {
    slug: 'confidentialite',
    kicker: 'Informations légales',
    title: 'Politique de confidentialité',
    intro:
      `${COMPANY.legalName} traite les données personnelles des utilisateurs du site dans le respect de la loi ` +
      "n° 09-08 relative à la protection des personnes physiques à l'égard du traitement des données à caractère " +
      'personnel.',
    legal: true,
    updatedAt: LEGAL_UPDATED,
    sections: [
      {
        heading: 'Données traitées',
        items: [
          'Compte client : nom, prénom, fonction, e-mail et téléphone professionnels, établissement, ICE, adresses.',
          'Commandes, devis, factures et panier.',
          'Messages envoyés depuis la page Contact.',
          'Données techniques nécessaires à la sécurité du site (journaux de connexion).',
        ],
      },
      {
        heading: 'Finalités',
        items: [
          'Gérer les comptes, les commandes, la livraison, la facturation et le recouvrement.',
          'Répondre aux demandes de devis et aux messages.',
          'Assurer la sécurité du site : verrouillage après plusieurs échecs de connexion, réinitialisation du mot de passe.',
          "Envoyer la veille scientifique aux abonnés qui l'ont demandée.",
        ],
      },
      {
        heading: 'Conservation et sécurité',
        paragraphs: [
          'Les mots de passe ne sont jamais conservés en clair. Les données de compte sont conservées tant que le ' +
            'compte est actif ; les pièces comptables (commandes, factures) le sont pendant la durée légale. Un ' +
            "panier sans compte est effacé après 30 jours d'inactivité.",
        ],
      },
      {
        heading: 'Destinataires',
        paragraphs: [
          'Les données sont destinées aux services de LabEco Maroc et, pour la seule livraison, aux transporteurs. ' +
            'Elles ne sont ni vendues ni cédées à des tiers.',
        ],
      },
      {
        heading: 'Vos droits',
        paragraphs: [
          `Vous disposez d'un droit d'accès, de rectification et d'opposition, à exercer par e-mail à ` +
            `${COMPANY.privacyEmail}. Vous pouvez également saisir la Commission nationale de contrôle de la ` +
            'protection des données à caractère personnel (CNDP).',
          `Déclaration ou autorisation CNDP : ${TO_FILL}.`,
        ],
      },
    ],
    related: [
      { label: 'Mentions légales', link: '/mentions-legales' },
      { label: 'Exercer mes droits', link: '/contact', query: { sujet: 'compte' } },
    ],
  },
};

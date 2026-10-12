export interface BrandLogo {
  name: string;
  logo: string;
}

/**
 * Marques affichées sur l'accueil et la page Partenaires, classées par nombre
 * de produits au catalogue (Cytiva compte aussi HyClone, Whatman et Pall Lab).
 * Les logos sont recadrés sur un canevas commun de 360 × 160, à surface
 * visuelle égale : carrés et allongés pèsent autant.
 */
export const BRANDS: BrandLogo[] = [
  { name: 'VWR Collection', logo: 'assets/img/marques/vwr-collection.png' },
  { name: 'Cytiva', logo: 'assets/img/marques/cytiva.png' },
  { name: 'DuPont', logo: 'assets/img/marques/dupont.png' },
  { name: 'SIOEN', logo: 'assets/img/marques/sioen.png' },
  { name: 'Palbam Class', logo: 'assets/img/marques/palbam.png' },
  { name: 'Medicom', logo: 'assets/img/marques/medicom.png' },
  { name: 'MP Biomedicals', logo: 'assets/img/marques/mp-biomedicals.png' },
  { name: 'VITLAB', logo: 'assets/img/marques/vitlab.png' },
  { name: 'Gemini Bio-Products', logo: 'assets/img/marques/gemini-bio-products.png' },
  { name: 'BODE', logo: 'assets/img/marques/bode.png' },
  { name: 'SureScreen Diagnostics', logo: 'assets/img/marques/surescreen.png' },
  { name: 'BOCHEM', logo: 'assets/img/marques/bochem.png' },
  { name: 'Tuttnauer', logo: 'assets/img/marques/tuttnauer.png' },
  { name: 'Treston', logo: 'assets/img/marques/treston.png' },
  { name: 'Ahlstrom', logo: 'assets/img/marques/ahlstrom.png' },
  { name: 'Rockland', logo: 'assets/img/marques/rockland.png' },
  { name: 'Lenz', logo: 'assets/img/marques/lenz.png' },
];

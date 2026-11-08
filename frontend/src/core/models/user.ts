export type UserRole = 'client' | 'admin';

/**
 * Site depuis lequel on se connecte : la boutique n'ouvre de session qu'aux
 * clients, la console qu'aux administrateurs (règle d'identity-service).
 */
export type AuthSpace = 'boutique' | 'console';

/** Rôle admis par chaque site. */
export const SPACE_ROLE: Record<AuthSpace, UserRole> = { boutique: 'client', console: 'admin' };

export interface User {
  id: string;
  firstName: string;
  lastName: string;
  email: string;
  role: UserRole;
  company: string;
  /** Identifiant Commun de l'Entreprise (registre marocain). */
  ice: string;
  laboratoryType: string;
  city: string;
  phone: string;
  /** Encours autorisé sur le compte B2B, en DH HT. */
  creditLimit: number;
  creditUsed: number;
  accountManager: string;
  /** Statut du laboratoire : « en-validation » tant que LabEco ne l'a pas validé. */
  organizationStatus?: 'en-validation' | 'active' | 'suspendue' | 'fermee' | '';
  /** Délai de paiement accordé au laboratoire, en jours ; 0 = paiement à la commande. */
  paymentTermsDays?: number;
}

export interface Credentials {
  email: string;
  password: string;
  rememberMe?: boolean;
  /** Renseigné par AuthService d'après le site : l'écran de connexion n'a pas à s'en soucier. */
  space?: AuthSpace;
}

/** Charge utile de l'inscription « Laboratoire Pro ». */
export interface RegistrationPayload {
  company: string;
  ice: string;
  laboratoryType: string;
  firstName: string;
  lastName: string;
  role: string;
  email: string;
  phone: string;
  password: string;
  address: string;
  city: string;
  postalCode: string;
  acceptsTerms: boolean;
  wantsNewsletter: boolean;
}

export interface AuthSession {
  user: User;
  /** JWT signé par identity-service (HS256), transmis par l'intercepteur. */
  token: string;
  /** Échéance du jeton, en millisecondes comme Date.now(). */
  expiresAt: number;
}

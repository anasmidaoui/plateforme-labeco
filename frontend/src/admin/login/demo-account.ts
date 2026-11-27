/**
 * Compte de démonstration proposé sur l'écran de connexion de la console.
 *
 * Aucun par défaut : c'est ce fichier qui part dans toute compilation, la
 * production comprise. Seule la configuration « development » d'angular.json
 * (ng serve admin) le remplace par demo-account.development.ts, le seul
 * endroit du front où figurent ces identifiants. Une compilation de
 * production ne les contient donc pas, même dans son code JavaScript.
 */
export interface DemoAccount {
  email: string;
  password: string;
}

export const DEMO_ACCOUNT: DemoAccount | null = null;

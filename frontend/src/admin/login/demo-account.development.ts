/**
 * Compilation de développement seulement (ng serve admin) : remplace
 * demo-account.ts, voir fileReplacements dans angular.json. Le compte est
 * celui de db/demo d'identity-service, qui n'existe qu'en développement et
 * en test (LABECO_ENVIRONMENT).
 */
export interface DemoAccount {
  email: string;
  password: string;
}

export const DEMO_ACCOUNT: DemoAccount | null = { email: 'admin@labeco.ma', password: 'labeco' };

-- Rôles : « Gestionnaire RH » et « DGA Finances » fusionnent en un seul rôle « DGA Finances et RH »
-- (DGA_FINANCES) ; nouveau rôle DGA Tech (DGA_TECH).
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-29-categorie-membre.sql.
-- L'application accepte DGA_TECH sans ce script (RoleColumnMigration retire la contrainte au
-- démarrage) ; tant que ce script n'a pas tourné, un compte GESTIONNAIRE_RH a les mêmes droits
-- que DGA_FINANCES.
BEGIN;

ALTER TABLE agents DROP CONSTRAINT IF EXISTS agents_role_check;
UPDATE agents SET role = 'DGA_FINANCES' WHERE role = 'GESTIONNAIRE_RH';

COMMIT;

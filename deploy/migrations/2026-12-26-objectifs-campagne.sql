-- Objectifs des campagnes saisis par l'utilisateur : objectif total de foyers de la campagne et
-- objectif journalier propre à chaque membre de l'équipe.
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-24b-previsions-remuneration-journaliere.sql.
-- L'application crée aussi ces colonnes au démarrage (Hibernate ddl-auto=update) : ce script
-- sert à préparer ou vérifier la base à l'avance.
BEGIN;

-- Campagne : objectif total de foyers (vide = calculé à partir des objectifs de l'équipe).
ALTER TABLE campagnes ADD COLUMN IF NOT EXISTS objectif_total integer;

-- Membre de l'équipe : objectif journalier propre (vide = objectif par défaut de la campagne).
ALTER TABLE campagne_membres ADD COLUMN IF NOT EXISTS objectif_jour integer;

COMMIT;

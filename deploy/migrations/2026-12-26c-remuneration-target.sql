-- Rémunération « selon le target » (montant par jour où le target journalier de foyers est atteint).
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-26b-grade-contrat.sql.
-- L'application fait aussi ce changement au démarrage (ModeRemunerationColumnMigration) : ce
-- script sert à préparer ou vérifier la base à l'avance.
BEGIN;

-- Les contraintes CHECK créées par Hibernate figent la liste des modes : elles refuseraient OBJECTIF.
ALTER TABLE contrats DROP CONSTRAINT IF EXISTS contrats_mode_remuneration_check;
ALTER TABLE baremes_campagne DROP CONSTRAINT IF EXISTS baremes_campagne_mode_remuneration_check;

COMMIT;

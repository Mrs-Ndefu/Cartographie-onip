-- Rémunération « selon le target » (montant par jour où le target journalier de foyers est atteint)
-- et réglage du target des chefs d'équipe (leurs propres foyers ou ceux de leur équipe).
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-26b-grade-contrat.sql.
-- L'application fait aussi ces changements au démarrage (colonne par Hibernate, contraintes par
-- ModeRemunerationColumnMigration) : ce script sert à préparer ou vérifier la base à l'avance.
BEGIN;

-- Les contraintes CHECK créées par Hibernate figent la liste des modes : elles refuseraient OBJECTIF.
ALTER TABLE contrats DROP CONSTRAINT IF EXISTS contrats_mode_remuneration_check;
ALTER TABLE baremes_campagne DROP CONSTRAINT IF EXISTS baremes_campagne_mode_remuneration_check;

-- Campagne : foyers comptés pour le target d'un chef d'équipe (vide = PROPRES).
ALTER TABLE campagnes ADD COLUMN IF NOT EXISTS target_chef varchar(10);

COMMIT;

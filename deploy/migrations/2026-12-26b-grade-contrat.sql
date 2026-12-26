-- Grade de l'agent ONIP sur son ordre de mission (DG, DGA, Directeur… ou grade saisi).
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-26-objectifs-campagne.sql.
-- L'application crée aussi cette colonne au démarrage (Hibernate ddl-auto=update) : ce script
-- sert à préparer ou vérifier la base à l'avance.
BEGIN;

ALTER TABLE contrats ADD COLUMN IF NOT EXISTS grade varchar(80);

COMMIT;

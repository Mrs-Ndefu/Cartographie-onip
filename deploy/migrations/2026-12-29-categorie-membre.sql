-- Paie par catégorie : la catégorie (ligne de la grille) est choisie à l'affectation d'une personne
-- à une campagne, et l'extra est fixé par catégorie dans la grille.
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-26d-notifications.sql.
-- L'application crée aussi ces colonnes au démarrage (Hibernate) : ce script sert à préparer ou
-- vérifier la base à l'avance.
BEGIN;

ALTER TABLE campagne_membres ADD COLUMN IF NOT EXISTS categorie varchar(120);
ALTER TABLE baremes_campagne ADD COLUMN IF NOT EXISTS extra numeric(14,2);

COMMIT;

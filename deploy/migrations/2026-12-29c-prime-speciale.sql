-- Prime spéciale : montant saisi à la main par le DGA Tech, personne par personne, sur un jour de
-- présence (agent ou chef d'équipe). Il s'ajoute au transport, à la prime et à l'extra.
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-29b-roles-dga.sql.
-- L'application crée aussi ces colonnes au démarrage (Hibernate).
BEGIN;

ALTER TABLE attendances ADD COLUMN IF NOT EXISTS prime_speciale_montant numeric(14,2);
ALTER TABLE attendances ADD COLUMN IF NOT EXISTS prime_speciale_par varchar(200);

COMMIT;

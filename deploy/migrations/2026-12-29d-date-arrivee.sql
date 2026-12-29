-- Arrivée différée dans une campagne : la personne finit encore une autre campagne au début de
-- celle-ci et n'y compte (paie, foyers, présences) qu'à partir du lendemain de sa fin.
ALTER TABLE campagne_membres ADD COLUMN IF NOT EXISTS date_arrivee date;
-- Zone de la campagne où la personne passe automatiquement le jour de son arrivée.
ALTER TABLE campagne_membres ADD COLUMN IF NOT EXISTS zone_arrivee_id uuid REFERENCES zones(id);

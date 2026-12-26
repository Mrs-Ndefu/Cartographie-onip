-- Notifications enregistrées (cloche du tableau de bord), ex. état de paie soumis à la DGA
-- Finances et à la Direction générale.
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-26c-remuneration-target.sql.
-- L'application crée aussi cette table au démarrage (Hibernate ddl-auto=update) : ce script sert
-- à préparer ou vérifier la base à l'avance.
BEGIN;

CREATE TABLE IF NOT EXISTS notifications (
    id              uuid PRIMARY KEY,
    destinataire_id uuid         NOT NULL,
    titre           varchar(200) NOT NULL,
    message         varchar(500),
    lien            varchar(300),
    cree_le         timestamp(6) with time zone NOT NULL,
    lu_le           timestamp(6) with time zone
);
CREATE INDEX IF NOT EXISTS idx_notifications_destinataire ON notifications (destinataire_id, lu_le);

COMMIT;

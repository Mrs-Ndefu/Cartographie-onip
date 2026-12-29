package com.onip.facm01.acces;

import com.onip.facm01.agent.AccountGuard;
import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.notification.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Circuit de la demande d'accès aux montants : l'administrateur (ou le super admin non principal)
 * demande avec un commentaire ; le DGA Tech et la DGA Finances et RH sont notifiés ; l'un d'eux
 * approuve ou rejette, et le demandeur est notifié. Un accès approuvé peut être retiré.
 */
@Service
public class AccesChiffresService {

    static final String LIEN = "/dashboard/acces-chiffres";
    private static final List<AgentRole> DECIDEURS = List.of(AgentRole.DGA_TECH, AgentRole.DGA_FINANCES, AgentRole.GESTIONNAIRE_RH);

    private final DemandeAccesChiffresRepository demandes;
    private final NotificationService notifications;
    private final AccountGuard accountGuard;

    public AccesChiffresService(DemandeAccesChiffresRepository demandes, NotificationService notifications, AccountGuard accountGuard) {
        this.demandes = demandes;
        this.notifications = notifications;
        this.accountGuard = accountGuard;
    }

    /** Qui décide : DGA Tech et DGA Finances et RH. */
    public static boolean decideur(Agent a) {
        return a != null && (a.getRole() == AgentRole.DGA_TECH || a.getRole().isDgaFinances());
    }

    /** Peut demander : un compte à qui les montants sont cachés (administrateur, super admin non principal). */
    public boolean peutDemander(Agent a) {
        return accountGuard.adminSansChiffres(a);
    }

    @Transactional(readOnly = true)
    public Optional<DemandeAccesChiffres> derniere(UUID agentId) {
        return demandes.findFirstByAgentIdOrderByDemandeLeDesc(agentId);
    }

    @Transactional(readOnly = true)
    public List<DemandeAccesChiffres> toutes() {
        return demandes.findAllByOrderByDemandeLeDesc();
    }

    @Transactional(readOnly = true)
    public long enAttente() {
        return demandes.countByStatut(DemandeAccesChiffres.Statut.EN_ATTENTE);
    }

    @Transactional
    public DemandeAccesChiffres demander(Agent a, String commentaire) {
        if (!peutDemander(a)) {
            throw new IllegalArgumentException("Vous avez déjà accès aux montants.");
        }
        if (demandes.existsByAgentIdAndStatut(a.getId(), DemandeAccesChiffres.Statut.EN_ATTENTE)) {
            throw new IllegalArgumentException("Une demande est déjà en attente de réponse.");
        }
        String c = texte(commentaire, true, "Expliquez votre demande dans le commentaire.");
        DemandeAccesChiffres d = demandes.save(new DemandeAccesChiffres(a.getId(), a.getFullName(), a.getUsername(), c));
        notifications.notifierRoles(DECIDEURS, "Demande d'accès aux montants : " + a.getFullName(),
                a.getFullName() + " (" + a.getRole().label() + ") demande à voir et saisir les montants : « " + c + " ».", LIEN);
        return d;
    }

    @Transactional
    public DemandeAccesChiffres approuver(UUID id, Agent par, String reponse) {
        DemandeAccesChiffres d = enAttente(id, par);
        String r = texte(reponse, false, null);
        d.decider(DemandeAccesChiffres.Statut.APPROUVEE, par.getFullName(), r);
        notifications.notifierAgent(d.getAgentId(), "Votre demande d'accès aux montants a été approuvée",
                "Approuvée par " + par.getFullName() + (r != null ? " : « " + r + " »" : "") + ". Vous voyez désormais les chiffres et pouvez saisir les montants.",
                "/dashboard/accueil");
        return d;
    }

    @Transactional
    public DemandeAccesChiffres rejeter(UUID id, Agent par, String reponse) {
        DemandeAccesChiffres d = enAttente(id, par);
        String r = texte(reponse, false, null);
        d.decider(DemandeAccesChiffres.Statut.REJETEE, par.getFullName(), r);
        notifications.notifierAgent(d.getAgentId(), "Votre demande a été rejetée",
                "Demande d'accès aux montants rejetée par " + par.getFullName() + (r != null ? " : « " + r + " »" : "") + ".", LIEN);
        return d;
    }

    @Transactional
    public DemandeAccesChiffres retirer(UUID id, Agent par) {
        exigerDecideur(par);
        DemandeAccesChiffres d = demandes.findById(id).orElseThrow(() -> new IllegalArgumentException("Demande introuvable."));
        if (d.getStatut() != DemandeAccesChiffres.Statut.APPROUVEE) {
            throw new IllegalArgumentException("Seul un accès approuvé peut être retiré.");
        }
        d.decider(DemandeAccesChiffres.Statut.RETIREE, par.getFullName(), d.getReponse());
        notifications.notifierAgent(d.getAgentId(), "Votre accès aux montants a été retiré",
                "Retiré par " + par.getFullName() + ". Les montants vous sont de nouveau réservés.", LIEN);
        return d;
    }

    private DemandeAccesChiffres enAttente(UUID id, Agent par) {
        exigerDecideur(par);
        DemandeAccesChiffres d = demandes.findById(id).orElseThrow(() -> new IllegalArgumentException("Demande introuvable."));
        if (d.getStatut() != DemandeAccesChiffres.Statut.EN_ATTENTE) {
            throw new IllegalArgumentException("Cette demande a déjà reçu une réponse.");
        }
        return d;
    }

    private static void exigerDecideur(Agent par) {
        if (!decideur(par)) {
            throw new IllegalArgumentException("Seuls le DGA Tech et la DGA Finances et RH répondent aux demandes.");
        }
    }

    private static String texte(String t, boolean obligatoire, String manque) {
        String s = t == null ? "" : t.trim();
        if (s.isEmpty()) {
            if (obligatoire) {
                throw new IllegalArgumentException(manque);
            }
            return null;
        }
        if (s.length() > 500) {
            throw new IllegalArgumentException("Commentaire trop long (500 caractères au plus).");
        }
        return s;
    }
}

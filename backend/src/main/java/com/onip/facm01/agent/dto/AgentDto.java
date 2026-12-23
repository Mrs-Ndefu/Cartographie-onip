package com.onip.facm01.agent.dto;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.zone.Zone;
import com.onip.facm01.agent.AgentRole;

import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

public record AgentDto(
        UUID id,
        String username,
        // Matricule ONIP (ONIP-00012) : identifiant stable, utilisable aussi pour se connecter.
        String matricule,
        String fullName,
        AgentRole role,
        boolean active,
        Instant createdAt,
        String photoDataUrl,
        UUID zoneId,
        String zoneCode,
        String zoneLabel,
        String zonePlace,
        // Repris séparément de zonePlace (qui les concatène pour l'affichage) : l'app Android en
        // a besoin sous cette forme pour restreindre les listes province/ville/commune de la
        // saisie terrain à la zone de l'agent (cf. CaptureScreen côté Android).
        String zoneProvince,
        String zoneVille,
        // Communes / quartiers où travaille l'agent : ceux que son superviseur ou son chef
        // d'équipe lui a confiés, sinon toute la zone (cf. Agent#getEffectiveQuartiers). La
        // saisie mobile ne propose que ceux-là.
        List<String> zoneCommunes,
        List<String> zoneQuartiers,
        // Ce qui a été explicitement confié (vide = toute la zone), pour les écrans d'affectation.
        List<String> assignedCommunes,
        List<String> assignedQuartiers,
        // SUPERVISEUR : zones qu'il encadre.
        List<UUID> supervisedZoneIds,
        List<String> supervisedZoneLabels,
        // Zones de travail (plusieurs pour un chef d'équipe, sinon la zone unique) : l'app limite
        // province / ville / communes à celles-ci.
        List<ZoneInfo> zones,
        UUID superviseurId,
        String superviseurName,
        // Auteur du compte (« NOM (Profil) », « Super admin » pour le principal) ; null si inconnu.
        String createdByLabel,
        // Jamais rempli par from(Agent) ci-dessous (toujours null) — seule
        // withGeneratedPassword(Agent) le renseigne. Ce DTO est renvoyé par l'API REST (login,
        // /me...) et pour afficher sa PROPRE fiche (profil, topbar) ; un mot de passe en clair
        // n'a rien à faire dans ces réponses-là. Ne circule que dans "Gérer" (cf.
        // AgentAdminController.list, agents.html), la seule page où un ADMIN consulte le dernier
        // mot de passe généré pour un AUTRE compte.
        String generatedPassword) {

    public static AgentDto from(Agent agent) {
        return build(agent, null);
    }

    public static AgentDto withGeneratedPassword(Agent agent) {
        return build(agent, agent.getGeneratedPassword());
    }

    private static AgentDto build(Agent agent, String generatedPassword) {
        String photoDataUrl = null;
        if (agent.getPhoto() != null && agent.getPhoto().length > 0 && agent.getPhotoContentType() != null) {
            photoDataUrl = "data:" + agent.getPhotoContentType() + ";base64,"
                    + Base64.getEncoder().encodeToString(agent.getPhoto());
        }
        return new AgentDto(
                agent.getId(),
                agent.getUsername(),
                agent.getMatricule(),
                agent.getFullName(),
                agent.getRole(),
                agent.isActive(),
                agent.getCreatedAt(),
                photoDataUrl,
                agent.getZone() == null ? null : agent.getZone().getId(),
                agent.getZone() == null ? null : agent.getZone().getCode(),
                agent.getZone() == null ? null : agent.getZone().getLabel(),
                agent.getZone() == null ? null : agent.getZone().getPlace(),
                agent.getZone() == null ? null : agent.getZone().getProvince(),
                agent.getZone() == null ? null : agent.getZone().getVille(),
                agent.getZone() == null ? null : agent.getEffectiveCommunes(),
                agent.getZone() == null ? null : agent.getEffectiveQuartiers(),
                agent.getAssignedCommunes(),
                agent.getAssignedQuartiers(),
                agent.getSupervisedZones().stream().map(z -> z.getId()).toList(),
                agent.getSupervisedZones().stream().map(z -> z.getLabel()).toList(),
                agent.getWorkZones().stream().map(ZoneInfo::from).toList(),
                agent.getSuperviseur() == null ? null : agent.getSuperviseur().getId(),
                agent.getSuperviseur() == null ? null : agent.getSuperviseur().getFullName(),
                agent.getCreatedByLabel(),
                generatedPassword);
    }

    public record ZoneInfo(UUID id, String code, String label, String province, String ville,
                           List<String> communes, List<String> quartiers) {
        static ZoneInfo from(Zone z) {
            return new ZoneInfo(z.getId(), z.getCode(), z.getLabel(), z.getProvince(), z.getVille(),
                    z.getCommunes(), z.getQuartiers());
        }
    }
}

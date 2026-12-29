package com.onip.facm01.campagne;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampagneMembreRepository extends JpaRepository<CampagneMembre, UUID> {

    List<CampagneMembre> findByCampagne_Id(UUID campagneId);

    Optional<CampagneMembre> findByCampagne_IdAndAgent_Id(UUID campagneId, UUID agentId);

    List<CampagneMembre> findByAgent_Id(UUID agentId);

    boolean existsByAgent_Id(UUID agentId);

    /** Appartenances à une campagne non clôturée (deux possibles quand la personne finit une campagne en arrivant dans une autre). */
    @Query("select m from CampagneMembre m where m.agent.id in :agentIds and m.campagne.statut <> com.onip.facm01.campagne.CampagneStatut.CLOTUREE")
    List<CampagneMembre> findOuvertesForAgents(@Param("agentIds") Collection<UUID> agentIds);

    /** Arrivées différées du jour (ou passées) dont la zone n'a pas encore été changée. */
    @Query("select m from CampagneMembre m where m.zoneArrivee is not null and m.dateArrivee <= :jour "
            + "and m.campagne.statut <> com.onip.facm01.campagne.CampagneStatut.CLOTUREE")
    List<CampagneMembre> findArriveesDues(@Param("jour") java.time.LocalDate jour);

    /** Comptes membres d'au moins une campagne non clôturée. */
    @Query("select distinct m.agent.id from CampagneMembre m where m.campagne.statut <> com.onip.facm01.campagne.CampagneStatut.CLOTUREE")
    java.util.Set<UUID> agentsEnCampagne();

    long countByCampagne_Id(UUID campagneId);
}

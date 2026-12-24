package com.onip.facm01.conge;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CongeRepository extends JpaRepository<Conge, UUID> {

    List<Conge> findByDossier_IdOrderByDateDebutDesc(UUID dossierId);

    List<Conge> findByStatut(StatutConge statut);
}

package com.onip.facm01.campagne;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CampagneRepository extends JpaRepository<Campagne, UUID> {

    List<Campagne> findAllByOrderByDateDebutDesc();

    long countByStatut(CampagneStatut statut);
}

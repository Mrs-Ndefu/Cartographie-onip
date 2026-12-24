package com.onip.facm01.contrat;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BaremeRepository extends JpaRepository<Bareme, UUID> {

    List<Bareme> findByCampagne_IdOrderByFonctionAsc(UUID campagneId);

    List<Bareme> findByCampagne_IdIn(List<UUID> campagneIds);
}

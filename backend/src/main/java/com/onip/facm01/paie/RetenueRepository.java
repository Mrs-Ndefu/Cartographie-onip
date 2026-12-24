package com.onip.facm01.paie;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RetenueRepository extends JpaRepository<Retenue, UUID> {

    List<Retenue> findAllByOrderByLibelleAsc();
}

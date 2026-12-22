package com.onip.facm01.paie;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProfilPaieRepository extends JpaRepository<ProfilPaie, UUID> {
}

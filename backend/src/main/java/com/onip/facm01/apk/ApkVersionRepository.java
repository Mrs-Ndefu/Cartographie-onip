package com.onip.facm01.apk;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApkVersionRepository extends JpaRepository<ApkVersion, UUID> {

    Optional<ApkVersion> findFirstByActifTrue();

    List<ApkVersion> findAllByOrderByVersionCodeDescImporteLeDesc();

    Optional<ApkVersion> findFirstByOrderByVersionCodeDesc();
}

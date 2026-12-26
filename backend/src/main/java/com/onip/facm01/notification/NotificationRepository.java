package com.onip.facm01.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    List<Notification> findTop10ByDestinataireIdAndLuLeIsNullOrderByCreeLeDesc(UUID destinataireId);

    long countByDestinataireIdAndLuLeIsNull(UUID destinataireId);

    List<Notification> findByDestinataireIdAndLuLeIsNull(UUID destinataireId);

    Optional<Notification> findByIdAndDestinataireId(UUID id, UUID destinataireId);

    List<Notification> findByDestinataireIdOrderByCreeLeDesc(UUID destinataireId);
}

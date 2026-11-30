package com.proyecto.fhce.library.repositories;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.proyecto.fhce.library.entities.Backup;
import com.proyecto.fhce.library.entities.BackupStatus;

public interface BackupRepository extends JpaRepository<Backup, Long> {
  Optional<Backup> findByCode(String code);

  Page<Backup> findByStatus(BackupStatus status, Pageable pageable);

  List<Backup> findByStatusOrderByCreatedAtDesc(BackupStatus status);

  List<Backup> findByStatusIn(java.util.Collection<BackupStatus> statuses);
}

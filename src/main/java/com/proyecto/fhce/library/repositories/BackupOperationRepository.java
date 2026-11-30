package com.proyecto.fhce.library.repositories;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.proyecto.fhce.library.entities.Backup;
import com.proyecto.fhce.library.entities.BackupOperation;
import com.proyecto.fhce.library.entities.BackupStatus;

public interface BackupOperationRepository extends JpaRepository<BackupOperation, Long> {
  Optional<BackupOperation> findByOperationId(String operationId);

  /**
   * Carga el backup asociado en la misma consulta (open-in-view está desactivado:
   * no hay sesión lazy).
   */
  @Query("select o from BackupOperation o left join fetch o.backup where o.operationId = :operationId")
  Optional<BackupOperation> findWithBackupByOperationId(@Param("operationId") String operationId);

  long countByStatusIn(Collection<BackupStatus> statuses);

  boolean existsByBackupAndStatusIn(Backup backup, Collection<BackupStatus> statuses);

  List<BackupOperation> findByStatusIn(Collection<BackupStatus> statuses);
}

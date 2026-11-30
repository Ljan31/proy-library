package com.proyecto.fhce.library.services.backup;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.proyecto.fhce.library.config.BackupProperties;
import com.proyecto.fhce.library.entities.Backup;
import com.proyecto.fhce.library.entities.BackupStatus;
import com.proyecto.fhce.library.repositories.BackupOperationRepository;
import com.proyecto.fhce.library.repositories.BackupRepository;
import com.proyecto.fhce.library.storage.BackupStorageService;

/**
 * Política de retención. Reglas que NUNCA se rompen:
 * - la copia COMPLETED más reciente no se elimina;
 * - se conservan al menos N copias verificadas (las más recientes);
 * - no se elimina una copia con una operación en curso.
 */
@Service
public class BackupRetentionService {
  private static final Logger log = LoggerFactory.getLogger(BackupRetentionService.class);

  private final BackupProperties props;
  private final BackupRepository backups;
  private final BackupOperationRepository ops;
  private final BackupStorageService storage;
  private final BackupStateService state;

  public BackupRetentionService(BackupProperties props, BackupRepository backups, BackupOperationRepository ops,
      BackupStorageService storage, BackupStateService state) {
    this.props = props;
    this.backups = backups;
    this.ops = ops;
    this.storage = storage;
    this.state = state;
  }

  /** Ids protegidos por las reglas de retención. */
  private Set<Long> protectedIds(List<Backup> completedNewestFirst) {
    Set<Long> keep = new HashSet<>();
    if (!completedNewestFirst.isEmpty()) {
      keep.add(completedNewestFirst.get(0).getId());
    }
    int verified = 0;
    for (Backup b : completedNewestFirst) {
      if (b.isVerified() && verified < props.getRetention().getMinVerifiedBackups()) {
        keep.add(b.getId());
        verified++;
      }
    }
    return keep;
  }

  /** Valida la eliminación manual con las mismas reglas de protección. */
  public void assertDeletable(Backup b) {
    if (b.getStatus().isActive()
        || ops.existsByBackupAndStatusIn(b, List.of(BackupStatus.QUEUED, BackupStatus.IN_PROGRESS))) {
      throw new com.proyecto.fhce.library.exception.BusinessException("El backup tiene una operación en curso");
    }
    if (b.getStatus() == BackupStatus.DELETED) {
      throw new com.proyecto.fhce.library.exception.BusinessException("El backup ya fue eliminado");
    }
    if (b.getStatus() == BackupStatus.COMPLETED
        && protectedIds(backups.findByStatusOrderByCreatedAtDesc(BackupStatus.COMPLETED)).contains(b.getId())) {
      throw new com.proyecto.fhce.library.exception.BusinessException(
          "Protegido por la política de retención (última copia válida o mínimo de copias verificadas)");
    }
  }

  /** Aplica la retención; devuelve cuántas copias eliminó. */
  public int apply() {
    List<Backup> completed = backups.findByStatusOrderByCreatedAtDesc(BackupStatus.COMPLETED);
    Set<Long> keep = protectedIds(completed);
    Instant cutoff = Instant.now().minus(Duration.ofDays(props.getRetention().getMaxAgeDays()));
    List<Backup> toDelete = new ArrayList<>();
    for (int i = 0; i < completed.size(); i++) {
      Backup b = completed.get(i);
      boolean excess = i >= props.getRetention().getMaxBackups();
      boolean old = b.getCreatedAt().isBefore(cutoff);
      if ((excess || old) && !keep.contains(b.getId())
          && !ops.existsByBackupAndStatusIn(b, List.of(BackupStatus.QUEUED, BackupStatus.IN_PROGRESS))) {
        toDelete.add(b);
      }
    }
    int deleted = 0;
    for (Backup b : toDelete) {
      try {
        if (storage.exists(b.getCode())) {
          storage.delete(b.getCode());
        }
        state.markDeleted(b.getId());
        deleted++;
      } catch (IOException | RuntimeException e) {
        log.warn("Retención: no se pudo eliminar {}", b.getCode());
      }
    }
    if (deleted > 0) {
      log.info("Retención: {} backups eliminados", deleted);
    }
    return deleted;
  }
}

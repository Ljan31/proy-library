package com.proyecto.fhce.library.services.backup;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.proyecto.fhce.library.entities.Backup;
import com.proyecto.fhce.library.entities.BackupOperation;
import com.proyecto.fhce.library.entities.BackupStatus;
import com.proyecto.fhce.library.entities.OperationType;
import com.proyecto.fhce.library.repositories.BackupOperationRepository;
import com.proyecto.fhce.library.repositories.BackupRepository;

/**
 * Único lugar donde se modifica el estado persistente. Cada método es una
 * transacción corta,
 * de modo que el progreso sea visible mientras el trabajo corre en otro hilo.
 */
@Service
public class BackupStateService {

  public record JobRef(Long backupId, String code, String operationId) {
  }

  private static final SecureRandom RND = new SecureRandom();
  private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

  private final BackupRepository backups;
  private final BackupOperationRepository ops;

  public BackupStateService(BackupRepository backups, BackupOperationRepository ops) {
    this.backups = backups;
    this.ops = ops;
  }

  @Transactional
  public JobRef createBackupJob(String user, String trigger) {
    String code;
    do {
      byte[] r = new byte[2];
      RND.nextBytes(r);
      code = "backup-" + TS.format(Instant.now()) + "-" + HexFormat.of().formatHex(r);
    } while (backups.findByCode(code).isPresent());
    Backup b = new Backup();
    b.setCode(code);
    b.changeStatus(BackupStatus.QUEUED);
    b.setRequestedBy(user);
    b.setTriggerSource(trigger);
    backups.save(b);
    BackupOperation o = newOp(OperationType.BACKUP, b, user);
    return new JobRef(b.getId(), code, o.getOperationId());
  }

  @Transactional
  public JobRef createOperation(OperationType type, Long backupId, String user) {
    Backup b = backups.findById(backupId).orElseThrow();
    BackupOperation o = newOp(type, b, user);
    return new JobRef(b.getId(), b.getCode(), o.getOperationId());
  }

  private BackupOperation newOp(OperationType type, Backup b, String user) {
    BackupOperation o = new BackupOperation();
    o.setOperationId(UUID.randomUUID().toString());
    o.setType(type);
    o.changeStatus(BackupStatus.QUEUED);
    o.setRequestedBy(user);
    o.setBackup(b);
    return ops.save(o);
  }

  @Transactional
  public void markRunning(String operationId) {
    BackupOperation o = ops.findByOperationId(operationId).orElseThrow();
    o.changeStatus(BackupStatus.IN_PROGRESS);
    o.setStartedAt(Instant.now());
    if (o.getType() == OperationType.BACKUP) {
      Backup b = o.getBackup();
      b.changeStatus(BackupStatus.IN_PROGRESS);
      b.setStartedAt(o.getStartedAt());
    }
  }

  @Transactional
  public void progress(String operationId, int percent) {
    ops.findByOperationId(operationId).ifPresent(o -> o.setProgress(Math.max(o.getProgress(), Math.min(percent, 99))));
  }

  @Transactional
  public void completeBackup(String operationId, long totalSize, String manifestSha, String pgVersion,
      long durationMs) {
    BackupOperation o = ops.findByOperationId(operationId).orElseThrow();
    Backup b = o.getBackup();
    b.changeStatus(BackupStatus.COMPLETED);
    b.setFinishedAt(Instant.now());
    b.setDurationMs(durationMs);
    b.setTotalSizeBytes(totalSize);
    b.setManifestSha256(manifestSha);
    b.setPgVersion(pgVersion);
    b.setVerified(true); // el motor verificó todos los artefactos antes de publicar
    b.setLastVerifiedAt(b.getFinishedAt());
    finish(o, BackupStatus.COMPLETED, "Backup completado y verificado", null);
  }

  /** @param status FAILED o PARTIAL */
  @Transactional
  public void failBackup(String operationId, BackupStatus status, String message, String errorCode, long durationMs) {
    BackupOperation o = ops.findByOperationId(operationId).orElseThrow();
    Backup b = o.getBackup();
    b.changeStatus(status);
    b.setFinishedAt(Instant.now());
    b.setDurationMs(durationMs);
    b.setErrorMessage(trunc(message));
    finish(o, status, message, errorCode);
  }

  @Transactional
  public void finishOperation(String operationId, BackupStatus status, String message, String errorCode) {
    finish(ops.findByOperationId(operationId).orElseThrow(), status, message, errorCode);
  }

  @Transactional
  public void finishRestore(String operationId, String database, String filesDir, String message) {
    BackupOperation o = ops.findByOperationId(operationId).orElseThrow();
    o.setRestoredDatabase(database);
    o.setRestoredFilesDir(filesDir);
    finish(o, BackupStatus.COMPLETED, message, null);
  }

  /**
   * Resultado de una verificación posterior: si falla, el backup deja de ser
   * utilizable.
   */
  @Transactional
  public void recordVerification(String operationId, boolean ok, String message) {
    BackupOperation o = ops.findByOperationId(operationId).orElseThrow();
    Backup b = o.getBackup();
    b.setLastVerifiedAt(Instant.now());
    b.setVerified(ok);
    if (!ok) {
      b.changeStatus(BackupStatus.FAILED);
      b.setErrorMessage(trunc("Falló la verificación: " + message));
    }
    finish(o, ok ? BackupStatus.COMPLETED : BackupStatus.FAILED, message, ok ? null : "VERIFY_FAILED");
  }

  @Transactional
  public void markDeleted(Long backupId) {
    backups.findById(backupId).orElseThrow().changeStatus(BackupStatus.DELETED);
  }

  @Transactional
  public boolean cancelQueued(String operationId) {
    BackupOperation o = ops.findByOperationId(operationId).orElseThrow();
    if (o.getStatus() != BackupStatus.QUEUED) {
      return false;
    }
    if (o.getType() == OperationType.BACKUP) {
      o.getBackup().changeStatus(BackupStatus.CANCELLED);
    }
    finish(o, BackupStatus.CANCELLED, "Cancelado por el usuario", "CANCELLED");
    return true;
  }

  /**
   * Al arrancar: todo lo que quedó QUEUED/IN_PROGRESS pertenece a una ejecución
   * anterior que ya no existe.
   */
  @Transactional
  public int recoverInterrupted() {
    List<BackupOperation> stale = ops.findByStatusIn(List.of(BackupStatus.QUEUED, BackupStatus.IN_PROGRESS));
    for (BackupOperation o : stale) {
      if (o.getType() == OperationType.BACKUP && o.getBackup().getStatus().isActive()) {
        Backup b = o.getBackup();
        b.changeStatus(BackupStatus.FAILED);
        b.setFinishedAt(Instant.now());
        b.setErrorMessage("Interrumpido por reinicio de la aplicación");
      }
      finish(o, BackupStatus.FAILED, "Interrumpido por reinicio de la aplicación", "INTERRUPTED");
    }
    return stale.size();
  }

  private void finish(BackupOperation o, BackupStatus status, String message, String errorCode) {
    o.changeStatus(status);
    o.setFinishedAt(Instant.now());
    o.setProgress(status == BackupStatus.COMPLETED ? 100 : o.getProgress());
    o.setResultMessage(trunc(message));
    o.setErrorCode(errorCode);
  }

  private static String trunc(String s) {
    return s == null ? null : (s.length() > 490 ? s.substring(0, 490) : s);
  }
}

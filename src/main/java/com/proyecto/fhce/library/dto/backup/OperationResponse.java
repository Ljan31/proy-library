package com.proyecto.fhce.library.dto.backup;

import java.time.Instant;

import com.proyecto.fhce.library.entities.BackupOperation;
import com.proyecto.fhce.library.entities.BackupStatus;
import com.proyecto.fhce.library.entities.OperationType;

public record OperationResponse(String operationId, OperationType type, BackupStatus status, Long backupId,
    String backupCode, String requestedBy, int progress, Instant createdAt, Instant startedAt, Instant finishedAt,
    String message, String errorCode, String restoredDatabase, String restoredFilesDir) {

  /**
   * Debe invocarse con la operación cargada dentro de una transacción o con
   * backup ya inicializado.
   */
  public static OperationResponse from(BackupOperation o) {
    return new OperationResponse(o.getOperationId(), o.getType(), o.getStatus(),
        o.getBackup() == null ? null : o.getBackup().getId(), o.getBackup() == null ? null : o.getBackup().getCode(),
        o.getRequestedBy(), o.getProgress(), o.getCreatedAt(), o.getStartedAt(), o.getFinishedAt(),
        o.getResultMessage(), o.getErrorCode(), o.getRestoredDatabase(), o.getRestoredFilesDir());
  }
}

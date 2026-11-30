package com.proyecto.fhce.library.dto.backup;

import java.time.Instant;

import com.proyecto.fhce.library.entities.Backup;
import com.proyecto.fhce.library.entities.BackupStatus;

public record BackupResponse(Long id, String code, BackupStatus status, String type, String trigger, String requestedBy,
    Instant startedAt, Instant finishedAt, Long durationMs, Long totalSizeBytes, boolean verified,
    Instant lastVerifiedAt, String pgVersion, String errorMessage, Instant createdAt) {

  public static BackupResponse from(Backup b) {
    return new BackupResponse(b.getId(), b.getCode(), b.getStatus(), b.getType(), b.getTriggerSource(),
        b.getRequestedBy(), b.getStartedAt(), b.getFinishedAt(), b.getDurationMs(), b.getTotalSizeBytes(),
        b.isVerified(), b.getLastVerifiedAt(), b.getPgVersion(), b.getErrorMessage(), b.getCreatedAt());
  }
}

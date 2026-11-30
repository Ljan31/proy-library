package com.proyecto.fhce.library.entities;

import java.util.EnumSet;
import java.util.Set;

/** Estados de backups y operaciones, con transiciones explícitas. */
public enum BackupStatus {
  QUEUED, IN_PROGRESS, COMPLETED, FAILED, PARTIAL, CANCELLED, DELETED;

  private Set<BackupStatus> allowedNext() {
    return switch (this) {
      case QUEUED -> EnumSet.of(IN_PROGRESS, CANCELLED, FAILED);
      case IN_PROGRESS -> EnumSet.of(COMPLETED, FAILED, PARTIAL, CANCELLED);
      // un backup COMPLETED que luego falla la verificación pasa a FAILED; también
      // puede eliminarse
      case COMPLETED -> EnumSet.of(FAILED, DELETED);
      case FAILED, PARTIAL, CANCELLED -> EnumSet.of(DELETED);
      case DELETED -> EnumSet.noneOf(BackupStatus.class);
    };
  }

  public boolean canTransitionTo(BackupStatus next) {
    return allowedNext().contains(next);
  }

  public BackupStatus transition(BackupStatus next) {
    if (!canTransitionTo(next)) {
      throw new IllegalStateException("Transición de estado no permitida: " + this + " -> " + next);
    }
    return next;
  }

  public boolean isActive() {
    return this == QUEUED || this == IN_PROGRESS;
  }
}

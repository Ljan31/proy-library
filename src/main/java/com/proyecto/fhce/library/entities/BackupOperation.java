package com.proyecto.fhce.library.entities;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Trabajo persistente (backup, restore, verify, delete). Es la fuente de verdad
 * del estado de cada trabajo.
 */
@Entity
@Table(name = "backup_operations", indexes = { @Index(name = "idx_backup_ops_status", columnList = "status"),
    @Index(name = "idx_backup_ops_backup", columnList = "backup_id") })
public class BackupOperation {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  /** Identificador público (UUID), no secuencial. */
  @Column(name = "operation_id", nullable = false, unique = true, length = 36)
  private String operationId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private OperationType type;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private BackupStatus status;

  @Column(name = "requested_by", nullable = false, length = 60)
  private String requestedBy;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "backup_id")
  private Backup backup;

  @Column(name = "started_at")
  private Instant startedAt;
  @Column(name = "finished_at")
  private Instant finishedAt;
  @Column(nullable = false)
  private int progress;
  @Column(name = "result_message", length = 500)
  private String resultMessage;
  @Column(name = "error_code", length = 40)
  private String errorCode;
  @Column(name = "restored_database", length = 80)
  private String restoredDatabase;
  @Column(name = "restored_files_dir", length = 120)
  private String restoredFilesDir;
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @PrePersist
  void onCreate() {
    createdAt = Instant.now();
  }

  public void changeStatus(BackupStatus next) {
    this.status = (status == null) ? next : status.transition(next);
  }

  public Long getId() {
    return id;
  }

  public String getOperationId() {
    return operationId;
  }

  public void setOperationId(String v) {
    this.operationId = v;
  }

  public OperationType getType() {
    return type;
  }

  public void setType(OperationType v) {
    this.type = v;
  }

  public BackupStatus getStatus() {
    return status;
  }

  public String getRequestedBy() {
    return requestedBy;
  }

  public void setRequestedBy(String v) {
    this.requestedBy = v;
  }

  public Backup getBackup() {
    return backup;
  }

  public void setBackup(Backup v) {
    this.backup = v;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public void setStartedAt(Instant v) {
    this.startedAt = v;
  }

  public Instant getFinishedAt() {
    return finishedAt;
  }

  public void setFinishedAt(Instant v) {
    this.finishedAt = v;
  }

  public int getProgress() {
    return progress;
  }

  public void setProgress(int v) {
    this.progress = v;
  }

  public String getResultMessage() {
    return resultMessage;
  }

  public void setResultMessage(String v) {
    this.resultMessage = v;
  }

  public String getErrorCode() {
    return errorCode;
  }

  public void setErrorCode(String v) {
    this.errorCode = v;
  }

  public String getRestoredDatabase() {
    return restoredDatabase;
  }

  public void setRestoredDatabase(String v) {
    this.restoredDatabase = v;
  }

  public String getRestoredFilesDir() {
    return restoredFilesDir;
  }

  public void setRestoredFilesDir(String v) {
    this.restoredFilesDir = v;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}

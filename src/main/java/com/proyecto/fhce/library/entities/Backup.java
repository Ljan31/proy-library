package com.proyecto.fhce.library.entities;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/** Metadatos de un backup. No guarda credenciales ni rutas absolutas. */
@Entity
@Table(name = "backups", indexes = { @Index(name = "idx_backups_status", columnList = "status"),
    @Index(name = "idx_backups_created", columnList = "created_at") })
public class Backup {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  /** Nombre lógico y nombre de carpeta, generado por el servidor. */
  @Column(nullable = false, unique = true, length = 40)
  private String code;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private BackupStatus status;

  @Column(nullable = false, length = 20)
  private String type = "FULL";

  @Column(name = "trigger_source", nullable = false, length = 20)
  private String triggerSource;

  @Column(name = "requested_by", nullable = false, length = 60)
  private String requestedBy;

  @Column(name = "started_at")
  private Instant startedAt;
  @Column(name = "finished_at")
  private Instant finishedAt;
  @Column(name = "duration_ms")
  private Long durationMs;
  @Column(name = "total_size_bytes")
  private Long totalSizeBytes;
  @Column(name = "manifest_sha256", length = 64)
  private String manifestSha256;
  @Column(name = "pg_version", length = 80)
  private String pgVersion;
  @Column(nullable = false)
  private boolean verified;
  @Column(name = "last_verified_at")
  private Instant lastVerifiedAt;
  @Column(name = "error_message", length = 500)
  private String errorMessage;
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @PrePersist
  void onCreate() {
    createdAt = Instant.now();
    updatedAt = createdAt;
  }

  @PreUpdate
  void onUpdate() {
    updatedAt = Instant.now();
  }

  public void changeStatus(BackupStatus next) {
    this.status = (status == null) ? next : status.transition(next);
  }

  public Long getId() {
    return id;
  }

  public String getCode() {
    return code;
  }

  public void setCode(String code) {
    this.code = code;
  }

  public BackupStatus getStatus() {
    return status;
  }

  public String getType() {
    return type;
  }

  public String getTriggerSource() {
    return triggerSource;
  }

  public void setTriggerSource(String t) {
    this.triggerSource = t;
  }

  public String getRequestedBy() {
    return requestedBy;
  }

  public void setRequestedBy(String r) {
    this.requestedBy = r;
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

  public Long getDurationMs() {
    return durationMs;
  }

  public void setDurationMs(Long v) {
    this.durationMs = v;
  }

  public Long getTotalSizeBytes() {
    return totalSizeBytes;
  }

  public void setTotalSizeBytes(Long v) {
    this.totalSizeBytes = v;
  }

  public String getManifestSha256() {
    return manifestSha256;
  }

  public void setManifestSha256(String v) {
    this.manifestSha256 = v;
  }

  public String getPgVersion() {
    return pgVersion;
  }

  public void setPgVersion(String v) {
    this.pgVersion = v;
  }

  public boolean isVerified() {
    return verified;
  }

  public void setVerified(boolean v) {
    this.verified = v;
  }

  public Instant getLastVerifiedAt() {
    return lastVerifiedAt;
  }

  public void setLastVerifiedAt(Instant v) {
    this.lastVerifiedAt = v;
  }

  public String getErrorMessage() {
    return errorMessage;
  }

  public void setErrorMessage(String v) {
    this.errorMessage = v;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}

package com.proyecto.fhce.library.services.backup;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.proyecto.fhce.library.config.BackupProperties;
import com.proyecto.fhce.library.config.BackupSourceResolver;
import com.proyecto.fhce.library.core.BackupEngine;
import com.proyecto.fhce.library.core.BackupException;
import com.proyecto.fhce.library.core.BackupFormat;
import com.proyecto.fhce.library.core.BackupVerifier;
import com.proyecto.fhce.library.core.FileArchiver;
import com.proyecto.fhce.library.core.Hashing;
import com.proyecto.fhce.library.core.PostgresTool;
import com.proyecto.fhce.library.core.RestoreEngine;
import com.proyecto.fhce.library.dto.backup.BackupConfigResponse;
import com.proyecto.fhce.library.dto.backup.BackupHealthResponse;
import com.proyecto.fhce.library.dto.backup.BackupResponse;
import com.proyecto.fhce.library.dto.backup.OperationResponse;
import com.proyecto.fhce.library.entities.Backup;
import com.proyecto.fhce.library.entities.BackupOperation;
import com.proyecto.fhce.library.entities.BackupStatus;
import com.proyecto.fhce.library.entities.OperationType;
import com.proyecto.fhce.library.repositories.BackupOperationRepository;
import com.proyecto.fhce.library.repositories.BackupRepository;
import com.proyecto.fhce.library.storage.BackupStorageService;
import com.proyecto.fhce.library.exception.BadRequestException;
import com.proyecto.fhce.library.exception.BusinessException;
import com.proyecto.fhce.library.exception.ResourceNotFoundException;

/**
 * Orquestador del módulo: valida, registra el trabajo de forma persistente y lo
 * ejecuta en un pool dedicado.
 */
@Service
public class BackupService {
  private static final Logger log = LoggerFactory.getLogger(BackupService.class);
  private static final List<BackupStatus> ACTIVE = List.of(BackupStatus.QUEUED, BackupStatus.IN_PROGRESS);

  private final BackupProperties props;
  private final BackupStorageService storage;
  private final BackupStateService state;
  private final BackupSourceResolver sources;
  private final BackupRepository backups;
  private final BackupOperationRepository ops;
  private final BackupAuditService audit;
  private final BackupRetentionService retention;
  private final ExecutorService executor;
  private final String jdbcUrl;
  private final String dbUser;
  private final String dbPassword;
  private final String appName;

  private final Object admission = new Object();
  private final Map<String, FutureTask<Void>> pending = new ConcurrentHashMap<>();

  public BackupService(BackupProperties props, BackupStorageService storage, BackupStateService state,
      BackupSourceResolver sources, BackupRepository backups, BackupOperationRepository ops,
      BackupAuditService audit, BackupRetentionService retention,
      @Qualifier("backupExecutor") ExecutorService executor,
      @Value("${spring.datasource.url}") String jdbcUrl,
      @Value("${spring.datasource.username}") String dbUser,
      @Value("${spring.datasource.password}") String dbPassword,
      @Value("${spring.application.name:app}") String appName) {
    this.props = props;
    this.storage = storage;
    this.state = state;
    this.sources = sources;
    this.backups = backups;
    this.ops = ops;
    this.audit = audit;
    this.retention = retention;
    this.executor = executor;
    this.jdbcUrl = jdbcUrl;
    this.dbUser = dbUser;
    this.dbPassword = dbPassword;
    this.appName = appName;
  }

  // ------------------------------------------------------------------ arranque

  @EventListener(ApplicationReadyEvent.class)
  public void recoverOnStartup() {
    if (!props.isEnabled()) {
      return;
    }
    int n = state.recoverInterrupted();
    storage.cleanupStaging();
    if (n > 0) {
      log.warn("Se marcaron {} operaciones de backup interrumpidas como FAILED", n);
    }
  }

  // ------------------------------------------------------------------ helpers

  private void assertEnabled() {
    if (!props.isEnabled()) {
      throw new BusinessException("El módulo de backup está deshabilitado");
    }
  }

  private PostgresTool pg() {
    return new PostgresTool(PostgresTool.Connection.fromJdbc(jdbcUrl, dbUser, dbPassword),
        props.getPostgres().getBinDir(), props.getExecution().getTimeout());
  }

  private void checkCapacity() {
    if (ops.countByStatusIn(ACTIVE) >= props.getExecution().getMaxConcurrentJobs()) {
      throw new BusinessException("Ya hay una operación de backup/restore en curso. Intente cuando termine.");
    }
  }

  private void dispatch(String operationId, Runnable job) {
    FutureTask<Void> task = new FutureTask<>(() -> {
      try {
        job.run();
      } finally {
        pending.remove(operationId);
      }
    }, null);
    pending.put(operationId, task);
    executor.execute(task);
  }

  private static String safeMessage(Throwable e) {
    return e instanceof BackupException ? e.getMessage() : "Error inesperado (revise los logs del servidor)";
  }

  private static String summarize(List<String> problems) {
    String s = String.join("; ", problems);
    return s.length() > 480 ? s.substring(0, 480) : s;
  }

  private static long dirSize(Path dir) {
    long[] t = { 0 };
    try (var s = Files.walk(dir)) {
      s.filter(Files::isRegularFile).forEach(p -> {
        try {
          t[0] += Files.size(p);
        } catch (IOException ignored) {
          // estimación
        }
      });
    } catch (IOException ignored) {
      // estimación
    }
    return t[0];
  }

  private Backup find(Long id) {
    return backups.findById(id).orElseThrow(() -> new ResourceNotFoundException("Backup no encontrado: " + id));
  }

  // ------------------------------------------------------------------ backup

  public OperationResponse requestBackup(String trigger) {
    assertEnabled();
    String user = BackupAuditService.currentUser();
    BackupStateService.JobRef ref;
    synchronized (admission) {
      checkCapacity();
      ref = state.createBackupJob(user, trigger);
    }
    audit.event("BACKUP_SOLICITADO", ref.backupId(), Map.of("code", ref.code(), "trigger", trigger));
    dispatch(ref.operationId(), () -> runBackup(ref));
    return getOperation(ref.operationId());
  }

  private void runBackup(BackupStateService.JobRef ref) {
    long t0 = System.nanoTime();
    try {
      state.markRunning(ref.operationId());
      PostgresTool pg = pg();
      List<FileArchiver.Source> srcs = sources.resolve();
      long need = (long) ((pg.databaseSize(pg.database()) + BackupSourceResolver.totalBytes(srcs)) * 1.2);
      if (storage.usableBytes() < need) {
        throw new BackupException("Espacio en disco insuficiente para el backup");
      }
      Path staging = storage.createStaging(ref.code());
      BackupEngine.Outcome out = new BackupEngine(pg, appName).run(ref.code(), staging, srcs,
          p -> state.progress(ref.operationId(), p));
      long ms = (System.nanoTime() - t0) / 1_000_000;
      if (out.status() == BackupEngine.Status.COMPLETED) {
        storage.commit(ref.code());
        String sha = Hashing.sha256(storage.resolve(ref.code()).resolve(BackupFormat.MANIFEST_FILE));
        state.completeBackup(ref.operationId(), out.totalSize(), sha, out.manifest().versions().get("pgServer"), ms);
        log.info("Backup {} COMPLETED en {} ms", ref.code(), ms);
        try {
          retention.apply();
        } catch (RuntimeException e) {
          log.warn("La retención falló tras el backup {}", ref.code());
        }
      } else {
        storage.discardStaging(ref.code()); // un backup PARTIAL/FAILED jamás se publica como completo
        BackupStatus st = out.status() == BackupEngine.Status.PARTIAL ? BackupStatus.PARTIAL : BackupStatus.FAILED;
        state.failBackup(ref.operationId(), st, summarize(out.problems()), "BACKUP_" + st, ms);
        log.warn("Backup {} terminó {}: {}", ref.code(), st, summarize(out.problems()));
      }
    } catch (Throwable e) {
      log.error("Backup {} falló", ref.code(), e);
      try {
        storage.discardStaging(ref.code());
      } catch (RuntimeException ignored) {
        // limpieza best-effort
      }
      state.failBackup(ref.operationId(), BackupStatus.FAILED, safeMessage(e), "BACKUP_ERROR",
          (System.nanoTime() - t0) / 1_000_000);
    }
  }

  // ------------------------------------------------------------------ consulta

  @Transactional(readOnly = true)
  public Page<BackupResponse> list(BackupStatus status, Pageable pageable) {
    return (status == null ? backups.findAll(pageable) : backups.findByStatus(status, pageable))
        .map(BackupResponse::from);
  }

  @Transactional(readOnly = true)
  public BackupResponse get(Long id) {
    return BackupResponse.from(find(id));
  }

  public OperationResponse getOperation(String operationId) {
    return ops.findWithBackupByOperationId(operationId).map(OperationResponse::from)
        .orElseThrow(() -> new ResourceNotFoundException("Operación no encontrada"));
  }

  public OperationResponse cancel(String operationId) {
    FutureTask<Void> task = pending.get(operationId);
    if (task == null || !task.cancel(false) || !state.cancelQueued(operationId)) {
      throw new BusinessException("Solo se pueden cancelar operaciones que aún no iniciaron");
    }
    pending.remove(operationId);
    audit.event("BACKUP_OPERACION_CANCELADA", null, Map.of("operationId", operationId));
    return getOperation(operationId);
  }

  // ------------------------------------------------------------------
  // verificación

  public OperationResponse requestVerify(Long id) {
    assertEnabled();
    Backup b = find(id);
    if (b.getStatus() != BackupStatus.COMPLETED) {
      throw new BusinessException("Solo se pueden verificar backups COMPLETED");
    }
    BackupStateService.JobRef ref = admit(OperationType.VERIFY, b);
    audit.event("BACKUP_VERIFICACION_SOLICITADA", id, Map.of("code", b.getCode()));
    dispatch(ref.operationId(), () -> {
      try {
        state.markRunning(ref.operationId());
        BackupVerifier.Result r = new BackupVerifier(pg()).verify(storage.resolve(ref.code()));
        state.recordVerification(ref.operationId(), r.ok(),
            r.ok() ? "Integridad verificada" : summarize(r.problems()));
      } catch (Throwable e) {
        log.error("Verificación de {} falló", ref.code(), e);
        state.finishOperation(ref.operationId(), BackupStatus.FAILED, safeMessage(e), "VERIFY_ERROR");
      }
    });
    return getOperation(ref.operationId());
  }

  private BackupStateService.JobRef admit(OperationType type, Backup b) {
    synchronized (admission) {
      checkCapacity();
      return state.createOperation(type, b.getId(), BackupAuditService.currentUser());
    }
  }

  // ------------------------------------------------------------------ descarga

  public record Download(InputStream stream, String fileName, long size) {
  }

  public Download download(Long id, BackupStorageService.Artifact artifact) {
    assertEnabled();
    Backup b = find(id);
    if (b.getStatus() != BackupStatus.COMPLETED) {
      throw new BusinessException("Solo se pueden descargar backups COMPLETED");
    }
    try {
      Download d = new Download(storage.open(b.getCode(), artifact), b.getCode() + "-" + artifact.fileName(),
          storage.size(b.getCode(), artifact));
      audit.event("BACKUP_DESCARGADO", id, Map.of("code", b.getCode(), "artifact", artifact.name()));
      return d;
    } catch (IOException | BackupException e) {
      throw new ResourceNotFoundException("El artefacto solicitado no está disponible");
    }
  }

  // ------------------------------------------------------------------
  // eliminación

  public OperationResponse delete(Long id) {
    assertEnabled();
    Backup b = find(id);
    retention.assertDeletable(b);
    BackupStateService.JobRef ref;
    synchronized (admission) {
      ref = state.createOperation(OperationType.DELETE, id, BackupAuditService.currentUser());
    }
    try {
      state.markRunning(ref.operationId());
      if (storage.exists(b.getCode())) {
        storage.delete(b.getCode());
      }
      state.markDeleted(id);
      state.finishOperation(ref.operationId(), BackupStatus.COMPLETED, "Backup eliminado", null);
      audit.event("BACKUP_ELIMINADO", id, Map.of("code", b.getCode()));
    } catch (IOException | RuntimeException e) {
      log.error("No se pudo eliminar {}", b.getCode(), e);
      state.finishOperation(ref.operationId(), BackupStatus.FAILED, safeMessage(e), "DELETE_ERROR");
    }
    return getOperation(ref.operationId());
  }

  // ------------------------------------------------------------------ restore

  public OperationResponse requestRestore(Long id, String confirmation) {
    assertEnabled();
    Backup b = find(id);
    if (b.getStatus() != BackupStatus.COMPLETED) {
      throw new BusinessException("Solo se puede restaurar un backup COMPLETED");
    }
    if (confirmation == null || !confirmation.equals(b.getCode())) {
      throw new BadRequestException("Confirmación incorrecta: envíe el código exacto del backup (" + b.getCode() + ")");
    }
    BackupStateService.JobRef ref = admit(OperationType.RESTORE, b);
    audit.event("RESTORE_SOLICITADO", id, Map.of("code", b.getCode(), "target", "ISOLATED"));
    dispatch(ref.operationId(), () -> runRestore(ref));
    return getOperation(ref.operationId());
  }

  private void runRestore(BackupStateService.JobRef ref) {
    try {
      state.markRunning(ref.operationId());
      Path dir = storage.resolve(ref.code());
      if (storage.usableBytes() < dirSize(dir) * 2) {
        throw new BackupException("Espacio en disco insuficiente para restaurar");
      }
      RestoreEngine.Outcome o = new RestoreEngine(pg()).restoreIsolated(dir, storage.restoreRoot(),
          p -> state.progress(ref.operationId(), p));
      state.finishRestore(ref.operationId(), o.databaseName(), o.filesDirName(),
          "Restauración aislada verificada: " + o.tableCount() + " tablas, " + o.fileCount() + " archivos");
      log.info("Restore de {} COMPLETED en base aislada {}", ref.code(), o.databaseName());
    } catch (Throwable e) {
      log.error("Restore de {} falló", ref.code(), e);
      state.finishOperation(ref.operationId(), BackupStatus.FAILED, safeMessage(e), "RESTORE_ERROR");
    }
  }

  // ------------------------------------------------------------------
  // configuración y salud

  public BackupConfigResponse config() {
    var r = props.getRetention();
    return new BackupConfigResponse(props.isEnabled(), "local", props.getScheduler().isEnabled(),
        props.getScheduler().getCron(), props.getScheduler().getZone(), r.getMaxBackups(), r.getMinVerifiedBackups(),
        r.getMaxAgeDays(), props.getExecution().getMaxConcurrentJobs(), props.getExecution().getTimeout().toSeconds(),
        sources.resolve().stream().map(FileArchiver.Source::label).toList());
  }

  public BackupHealthResponse health() {
    List<String> problems = new java.util.ArrayList<>();
    String client = "N/D";
    String server = "N/D";
    long usable = -1;
    boolean writable = false;
    try {
      PostgresTool pg = pg();
      client = pg.clientVersion();
      server = pg.serverVersion();
      pg.assertCompatible();
    } catch (RuntimeException e) {
      problems.add("PostgreSQL: " + safeMessage(e));
    }
    try {
      usable = storage.usableBytes();
      writable = true;
    } catch (RuntimeException | IOException e) {
      problems.add("Almacenamiento no disponible");
    }
    List<String> missing = sources.resolve().stream().filter(s -> !Files.isDirectory(s.dir()))
        .map(FileArchiver.Source::label).toList();
    return new BackupHealthResponse(problems.isEmpty() ? "UP" : "DEGRADED", client, server, writable, usable,
        ops.countByStatusIn(ACTIVE), missing, problems);
  }
}

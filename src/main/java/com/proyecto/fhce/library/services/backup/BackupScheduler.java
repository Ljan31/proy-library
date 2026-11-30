package com.proyecto.fhce.library.services.backup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.proyecto.fhce.library.exception.BusinessException;

/**
 * Backups automáticos. Deshabilitado por defecto:
 * app.backup.scheduler.enabled=true para activarlo.
 */
@Component
@ConditionalOnProperty(name = "app.backup.scheduler.enabled", havingValue = "true")
public class BackupScheduler {
  private static final Logger log = LoggerFactory.getLogger(BackupScheduler.class);

  private final BackupService service;

  public BackupScheduler(BackupService service) {
    this.service = service;
  }

  @Scheduled(cron = "${app.backup.scheduler.cron}", zone = "${app.backup.scheduler.zone}")
  public void run() {
    try {
      service.requestBackup("SCHEDULED");
    } catch (BusinessException e) {
      log.warn("Backup programado omitido: {}", e.getMessage());
    } catch (RuntimeException e) {
      log.error("Backup programado falló al encolarse", e);
    }
  }
}

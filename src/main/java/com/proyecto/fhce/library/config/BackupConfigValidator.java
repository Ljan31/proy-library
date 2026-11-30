package com.proyecto.fhce.library.config;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import com.proyecto.fhce.library.core.FileArchiver;
import com.proyecto.fhce.library.storage.LocalBackupStorageService;

/**
 * Falla el arranque si el directorio de backups se solapa con carpetas
 * respaldadas (evita backups recursivos).
 */
@Component
public class BackupConfigValidator implements InitializingBean {
  private static final Logger log = LoggerFactory.getLogger(BackupConfigValidator.class);

  private final BackupProperties props;
  private final BackupSourceResolver sources;
  private final java.util.Optional<LocalBackupStorageService> local;

  public BackupConfigValidator(BackupProperties props, BackupSourceResolver sources,
      java.util.Optional<LocalBackupStorageService> local) {
    this.props = props;
    this.sources = sources;
    this.local = local;
  }

  @Override
  public void afterPropertiesSet() {
    if (!props.isEnabled() || local.isEmpty()) {
      return;
    }
    var base = local.get().basePath();
    List<FileArchiver.Source> srcs = sources.resolve();
    for (FileArchiver.Source s : srcs) {
      if (base.startsWith(s.dir()) || s.dir().startsWith(base)) {
        throw new IllegalStateException("app.backup.storage.local.directory se solapa con el directorio respaldado '"
            + s.label() + "'. Use una carpeta de backups separada.");
      }
    }
    log.info("Módulo Backup activo. Directorios respaldados: {}; scheduler: {}",
        srcs.stream().map(FileArchiver.Source::label).toList(),
        props.getScheduler().isEnabled() ? props.getScheduler().getCron() : "deshabilitado");
  }
}

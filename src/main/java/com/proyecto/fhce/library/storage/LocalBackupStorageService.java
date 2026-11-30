package com.proyecto.fhce.library.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.proyecto.fhce.library.config.BackupProperties;
import com.proyecto.fhce.library.core.BackupException;
import com.proyecto.fhce.library.core.BackupFormat;
import com.proyecto.fhce.library.core.RestoreEngine;

import jakarta.annotation.PostConstruct;

@Service
@ConditionalOnProperty(name = "app.backup.storage.local.enabled", havingValue = "true", matchIfMissing = true)
public class LocalBackupStorageService implements BackupStorageService {
  private static final Logger log = LoggerFactory.getLogger(LocalBackupStorageService.class);
  private static final String STAGING_PREFIX = ".tmp-";

  private final BackupProperties props;
  private Path base;

  public LocalBackupStorageService(BackupProperties props) {
    this.props = props;
  }

  @PostConstruct
  void init() {
    if (!props.isEnabled()) {
      return;
    }
    try {
      Path configured = Path.of(props.getStorage().getLocal().getDirectory()).toAbsolutePath().normalize();
      if (!Files.exists(configured)) {
        Files.createDirectories(configured);
      }
      try { // permisos restrictivos (solo el usuario del proceso)
        Files.setPosixFilePermissions(configured, PosixFilePermissions.fromString("rwx------"));
      } catch (UnsupportedOperationException | IOException e) {
        log.warn("No se pudieron aplicar permisos 700 al directorio de backups: verifíquelos manualmente");
      }
      this.base = configured.toRealPath();
      if (!Files.isWritable(base)) {
        throw new IllegalStateException("El directorio de backups no es escribible por el proceso");
      }
    } catch (IOException e) {
      throw new IllegalStateException(
          "No se pudo preparar el directorio de backups (app.backup.storage.local.directory)", e);
    }
  }

  /** Raíz real del almacenamiento; la usa el validador de arranque. */
  public Path basePath() {
    return base;
  }

  private Path requireBase() {
    if (base == null) {
      throw new BackupException("El módulo de backup está deshabilitado (app.backup.enabled=false)");
    }
    return base;
  }

  private static void checkCode(String code) {
    if (!BackupFormat.isValidCode(code)) {
      throw new BackupException("Identificador de backup no válido");
    }
  }

  @Override
  public Path createStaging(String code) throws IOException {
    checkCode(code);
    Path dir = requireBase().resolve(STAGING_PREFIX + code);
    Files.createDirectory(dir);
    return dir;
  }

  @Override
  public void commit(String code) throws IOException {
    checkCode(code);
    Files.move(requireBase().resolve(STAGING_PREFIX + code), requireBase().resolve(code),
        StandardCopyOption.ATOMIC_MOVE);
  }

  @Override
  public void discardStaging(String code) {
    checkCode(code);
    RestoreEngine.deleteTree(requireBase().resolve(STAGING_PREFIX + code));
  }

  @Override
  public boolean exists(String code) {
    checkCode(code);
    return Files.isDirectory(requireBase().resolve(code), LinkOption.NOFOLLOW_LINKS);
  }

  @Override
  public Path resolve(String code) {
    checkCode(code);
    Path p = requireBase().resolve(code).normalize();
    if (!p.startsWith(requireBase()) || !Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
      throw new BackupException("El backup no existe en el almacenamiento");
    }
    return p;
  }

  @Override
  public InputStream open(String code, Artifact artifact) throws IOException {
    return Files.newInputStream(resolve(code).resolve(artifact.fileName()), LinkOption.NOFOLLOW_LINKS);
  }

  @Override
  public long size(String code, Artifact artifact) throws IOException {
    return Files.size(resolve(code).resolve(artifact.fileName()));
  }

  @Override
  public void delete(String code) throws IOException {
    Path p = resolve(code);
    RestoreEngine.deleteTree(p);
    if (Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("No se pudo eliminar completamente el backup");
    }
  }

  @Override
  public Path restoreRoot() {
    return requireBase().resolve("restores");
  }

  @Override
  public long usableBytes() throws IOException {
    return Files.getFileStore(requireBase()).getUsableSpace();
  }

  @Override
  public void cleanupStaging() {
    if (base == null) {
      return;
    }
    try (var s = Files.list(base)) {
      s.filter(p -> p.getFileName().toString().startsWith(STAGING_PREFIX)).forEach(RestoreEngine::deleteTree);
    } catch (IOException e) {
      log.warn("No se pudo limpiar el staging de backups");
    }
  }
}

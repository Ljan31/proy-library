package com.proyecto.fhce.library.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

/**
 * Abstracción del almacenamiento de backups. Hoy solo existe
 * LocalBackupStorageService.
 * Para S3 u otro: implementar esta interfaz (descargando a un directorio
 * temporal en resolve())
 * y poner app.backup.storage.local.enabled=false. Los servicios de negocio no
 * cambian.
 */
public interface BackupStorageService {

  enum Artifact {
    DATABASE("database.dump"), FILES("files.zip"), MANIFEST("manifest.json"), CHECKSUMS("checksums.sha256");

    private final String fileName;

    Artifact(String fileName) {
      this.fileName = fileName;
    }

    public String fileName() {
      return fileName;
    }
  }

  /**
   * Crea el directorio temporal donde se genera el backup (nunca visible como
   * backup publicado).
   */
  Path createStaging(String code) throws IOException;

  /** Publica atómicamente el staging como backup terminado. */
  void commit(String code) throws IOException;

  void discardStaging(String code);

  boolean exists(String code);

  /** Ruta local de un backup publicado, ya validada. */
  Path resolve(String code);

  InputStream open(String code, Artifact artifact) throws IOException;

  long size(String code, Artifact artifact) throws IOException;

  void delete(String code) throws IOException;

  /** Carpeta de destino de las restauraciones aisladas. */
  Path restoreRoot();

  long usableBytes() throws IOException;

  /** Borra restos de ejecuciones interrumpidas (staging). */
  void cleanupStaging();
}

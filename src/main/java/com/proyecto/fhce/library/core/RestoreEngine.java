package com.proyecto.fhce.library.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Restauración AISLADA: crea una base nueva "<base>_restore_<id>" y un
 * directorio de archivos nuevo.
 * Nunca toca la base ni las carpetas de producción.
 *
 * Compensación ante fallos (la restauración no es atómica entre BD y archivos):
 * - archivos se extraen y verifican primero en un directorio temporal (no
 * afecta a nada);
 * - si falla la BD → se elimina la BD parcial y el temporal;
 * - si falla la publicación de archivos tras restaurar la BD → se elimina la BD
 * restaurada.
 */
public class RestoreEngine {

  public record Outcome(String databaseName, String filesDirName, int tableCount, int fileCount) {
  }

  private final PostgresTool pg;
  private static final SecureRandom RND = new SecureRandom();

  public RestoreEngine(PostgresTool pg) {
    this.pg = pg;
  }

  public Outcome restoreIsolated(Path backupDir, Path restoreRoot, IntConsumer progress) {
    // Fase 1: validación
    BackupVerifier.Result v = new BackupVerifier(pg).verify(backupDir);
    if (!v.ok()) {
      throw new BackupException("El backup no supera la verificación: " + String.join("; ", v.problems()));
    }
    BackupManifest m = v.manifest();
    progress.accept(15);

    String suffix = HexFormat.of().formatHex(randomBytes(4));
    String dbName = (pg.database().length() > 40 ? pg.database().substring(0, 40) : pg.database())
        .toLowerCase() + "_restore_" + suffix;
    Path filesTmp = restoreRoot.resolve("." + dbName + ".tmp");
    Path filesFinal = restoreRoot.resolve(dbName);
    boolean dbCreated = false;
    try {
      Files.createDirectories(restoreRoot);
      // Fase 2: archivos a temporal, validando rutas y hashes
      Files.createDirectory(filesTmp);
      List<String> problems = FileArchiver.scan(backupDir.resolve(BackupFormat.FILES_FILE), m.files(), filesTmp);
      if (!problems.isEmpty()) {
        throw new BackupException("Archivos inválidos: " + String.join("; ", problems));
      }
      progress.accept(40);

      // Fase 3: base de datos aislada
      pg.createDatabase(dbName);
      dbCreated = true;
      pg.restoreInto(backupDir.resolve(BackupFormat.DATABASE_FILE), dbName);
      progress.accept(80);

      // Fase 4: verificación final de la BD y publicación de archivos
      int tables = pg.tableCount(dbName);
      if (tables != m.database().tableCount()) {
        throw new BackupException("La base restaurada tiene " + tables + " tablas; se esperaban "
            + m.database().tableCount());
      }
      Files.move(filesTmp, filesFinal, StandardCopyOption.ATOMIC_MOVE);
      progress.accept(100);
      return new Outcome(dbName, filesFinal.getFileName().toString(), tables, m.files().size());
    } catch (BackupException | IOException e) {
      compensate(dbName, dbCreated, filesTmp);
      if (e instanceof BackupException be) {
        throw be;
      }
      throw new BackupException("Error de E/S durante la restauración", e);
    }
  }

  private void compensate(String dbName, boolean dbCreated, Path filesTmp) {
    if (dbCreated) {
      try {
        pg.dropDatabase(dbName);
      } catch (RuntimeException ignored) {
        // se informa en el estado de la operación; limpieza best-effort
      }
    }
    deleteTree(filesTmp);
  }

  public static void deleteTree(Path p) {
    if (p == null || !Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    try (var s = Files.walk(p)) {
      s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> {
        try {
          Files.deleteIfExists(x); // no sigue symlinks: borra el enlace, no su destino
        } catch (IOException ignored) {
          // best-effort
        }
      });
    } catch (IOException ignored) {
      // best-effort
    }
  }

  private static byte[] randomBytes(int n) {
    byte[] b = new byte[n];
    RND.nextBytes(b);
    return b;
  }
}

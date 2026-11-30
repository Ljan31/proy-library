package com.proyecto.fhce.library.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.proyecto.fhce.library.core.BackupEngine;
import com.proyecto.fhce.library.core.BackupException;
import com.proyecto.fhce.library.core.BackupVerifier;
import com.proyecto.fhce.library.core.FileArchiver;
import com.proyecto.fhce.library.core.PostgresTool;
import com.proyecto.fhce.library.core.RestoreEngine;

/**
 * Integración REAL con PostgreSQL (pg_dump / pg_restore). Se omite si no hay
 * base de pruebas.
 * Ejecutar con una BD DESECHABLE:
 * BACKUP_IT_JDBC_URL=jdbc:postgresql://localhost:5432/test_db
 * BACKUP_IT_USER=postgres BACKUP_IT_PASSWORD=... \
 * mvn test -Dtest=PostgresBackupIT
 * Requiere pg_dump/pg_restore/psql 16 en el PATH y permiso CREATEDB para el
 * usuario.
 */
class PostgresBackupIT {

  @TempDir
  Path tmp;

  @Test
  void backupVerificacionYRestoreAisladoReales() throws Exception {
    String url = System.getenv("BACKUP_IT_JDBC_URL");
    assumeTrue(url != null, "BACKUP_IT_JDBC_URL no definido: se omite la prueba con PostgreSQL real");
    var conn = PostgresTool.Connection.fromJdbc(url, System.getenv("BACKUP_IT_USER"),
        System.getenv("BACKUP_IT_PASSWORD"));
    var pg = new PostgresTool(conn, System.getenv().getOrDefault("PG_BIN_DIR", ""), Duration.ofMinutes(2));

    Path uploads = Files.createDirectories(tmp.resolve("uploads/portadas"));
    Files.write(uploads.resolve("a.png"), new byte[] { 1, 2, 3 });
    List<FileArchiver.Source> src = List.of(new FileArchiver.Source("portadas", uploads));

    String id = "backup-20261023-220000-a81f";
    Path staging = tmp.resolve(".tmp-" + id);
    var out = new BackupEngine(pg, "it").run(id, staging, src, p -> {
    });
    assertEquals(BackupEngine.Status.COMPLETED, out.status(), String.valueOf(out.problems()));
    Path published = Files.move(staging, tmp.resolve(id));
    assertTrue(new BackupVerifier(pg).verify(published).ok());

    var restored = new RestoreEngine(pg).restoreIsolated(published, tmp.resolve("restores"), p -> {
    });
    try {
      assertTrue(restored.databaseName().contains("_restore_"));
      assertEquals(out.manifest().database().tableCount(), pg.tableCount(restored.databaseName()));
      assertTrue(Files.exists(tmp.resolve("restores").resolve(restored.filesDirName()).resolve("portadas/a.png")));
    } finally {
      pg.dropDatabase(restored.databaseName());
    }

    // dump corrupto => restore rechazado y sin bases huérfanas
    Files.write(published.resolve("database.dump"), new byte[] { 9, 9, 9 });
    assertFalse(new BackupVerifier(pg).verify(published).ok());
    assertThrows(BackupException.class,
        () -> new RestoreEngine(pg).restoreIsolated(published, tmp.resolve("restores"), p -> {
        }));
  }
}

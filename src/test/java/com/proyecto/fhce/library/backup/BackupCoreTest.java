package com.proyecto.fhce.library.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.proyecto.fhce.library.core.BackupException;
import com.proyecto.fhce.library.core.BackupFormat;
import com.proyecto.fhce.library.core.BackupManifest;
import com.proyecto.fhce.library.core.BackupManifest.Artifact;
import com.proyecto.fhce.library.core.BackupVerifier;
import com.proyecto.fhce.library.core.FileArchiver;
import com.proyecto.fhce.library.core.Hashing;
import com.proyecto.fhce.library.core.PostgresTool;
import com.proyecto.fhce.library.core.ProcessRunner;
import com.proyecto.fhce.library.entities.BackupStatus;

/** Pruebas del motor que no requieren base de datos ni Spring. */
class BackupCoreTest {

  @TempDir
  Path tmp;
  Path uploads;
  static final String ID = "backup-20261023-220000-a81f";

  @BeforeEach
  void setUp() throws IOException {
    uploads = Files.createDirectories(tmp.resolve("uploads/portadas"));
    Files.write(uploads.resolve("a.png"), new byte[] { 1, 2, 3 });
    Files.createDirectories(uploads.resolve("sub"));
    Files.write(uploads.resolve("sub/b.png"), new byte[2048]);
  }

  /** Construye un backup válido en disco sin PostgreSQL (dump simulado). */
  private Path buildBackup() throws Exception {
    Path dir = Files.createDirectories(tmp.resolve("store").resolve(ID));
    Files.write(dir.resolve(BackupFormat.DATABASE_FILE), "PGDMP-fake".getBytes());
    var ar = FileArchiver.archive(List.of(new FileArchiver.Source("portadas", uploads)),
        dir.resolve(BackupFormat.FILES_FILE), Instant.now());
    var manifest = new BackupManifest(1, ID, Instant.now().toString(), Instant.now().toString(), "COMPLETED",
        List.of("DATABASE", "FILES"),
        List.of(
            new Artifact("database.dump", Files.size(dir.resolve("database.dump")),
                Hashing.sha256(dir.resolve("database.dump"))),
            new Artifact("files.zip", Files.size(dir.resolve("files.zip")), Hashing.sha256(dir.resolve("files.zip")))),
        ar.files(), List.of("portadas"), null, Map.of(), null, List.of());
    BackupVerifier.mapper().writeValue(dir.resolve(BackupFormat.MANIFEST_FILE).toFile(), manifest);
    StringBuilder sb = new StringBuilder();
    for (String n : List.of("database.dump", "files.zip", "manifest.json")) {
      sb.append(Hashing.sha256(dir.resolve(n))).append("  ").append(n).append('\n');
    }
    Files.writeString(dir.resolve(BackupFormat.CHECKSUMS_FILE), sb.toString());
    return dir;
  }

  @Test
  void backupValidoPasaVerificacion() throws Exception {
    assertTrue(new BackupVerifier(null).verify(buildBackup()).ok());
  }

  @Test
  void manifiestoManipuladoSeDetecta() throws Exception {
    Path dir = buildBackup();
    Path mf = dir.resolve("manifest.json");
    Files.writeString(mf, Files.readString(mf).replace("COMPLETED", "COMPLETEX"));
    assertFalse(new BackupVerifier(null).verify(dir).ok());
  }

  @Test
  void archivoCorruptoSeDetecta() throws Exception {
    Path dir = buildBackup();
    Files.write(dir.resolve("files.zip"), new byte[] { 0, 1, 2 });
    assertFalse(new BackupVerifier(null).verify(dir).ok());
  }

  @Test
  void artefactoFaltanteSeDetecta() throws Exception {
    Path dir = buildBackup();
    Files.delete(dir.resolve("database.dump"));
    assertFalse(new BackupVerifier(null).verify(dir).ok());
  }

  @Test
  void idDelManifiestoDebeCoincidirConLaCarpeta() throws Exception {
    Path dir = buildBackup();
    assertFalse(new BackupVerifier(null).verify(dir, "backup-20990101-000000-ffff").ok());
  }

  // @Test
  // void enlacesSimbolicosNoSeSiguen() throws Exception {
  // Path secret = Files.writeString(tmp.resolve("secreto.txt"), "TOP-SECRET");
  // Files.createSymbolicLink(uploads.resolve("link"), secret);
  // Files.createSymbolicLink(uploads.resolve("dirlink"), tmp);
  // var r = FileArchiver.archive(List.of(new FileArchiver.Source("portadas",
  // uploads)), tmp.resolve("o.zip"),
  // Instant.now());
  // assertEquals(2, r.files().size());
  // assertTrue(r.warnings().stream().anyMatch(w -> w.contains("Enlace
  // simbólico")));
  // assertFalse(new String(Files.readAllBytes(tmp.resolve("o.zip")),
  // "ISO-8859-1").contains("TOP-SECRET"));
  // }

  @Test
  void enlacesSimbolicosNoSeSiguen() throws Exception {
    Path secret = Files.writeString(
        tmp.resolve("secreto.txt"),
        "TOP-SECRET");

    try {
      Files.createSymbolicLink(
          uploads.resolve("link"),
          secret);

      Files.createSymbolicLink(
          uploads.resolve("dirlink"),
          tmp);

    } catch (IOException | UnsupportedOperationException | SecurityException e) {
      Assumptions.abort(
          "El sistema no permite crear enlaces simbólicos: " + e.getMessage());
    }

    var r = FileArchiver.archive(
        List.of(new FileArchiver.Source("portadas", uploads)),
        tmp.resolve("o.zip"),
        Instant.now());

    assertEquals(2, r.files().size());

    assertTrue(
        r.warnings().stream()
            .anyMatch(w -> w.contains("Enlace simbólico")));

    assertFalse(
        Files.readString(
            tmp.resolve("o.zip"),
            java.nio.charset.StandardCharsets.ISO_8859_1).contains("TOP-SECRET"));
  }

  @Test
  void zipSlipYRutasAbsolutasSeRechazan() throws Exception {
    Path evil = tmp.resolve("evil.zip");
    try (OutputStream os = Files.newOutputStream(evil); ZipOutputStream z = new ZipOutputStream(os)) {
      for (String n : List.of("../../pwned.txt", "/abs.txt", "a/../../x", "C:/win.txt")) {
        z.putNextEntry(new ZipEntry(n));
        z.write(1);
        z.closeEntry();
      }
    }
    Path dest = Files.createDirectory(tmp.resolve("dest"));
    List<String> problems = FileArchiver.scan(evil, List.of(), dest);
    assertEquals(4, problems.size());
    assertFalse(Files.exists(tmp.resolve("pwned.txt")));
    try (var s = Files.walk(dest)) {
      assertEquals(1, s.count()); // solo el directorio destino: nada se escribió
    }
  }

  @Test
  void extraccionCompruebaHashes() throws Exception {
    Path dir = buildBackup();
    BackupManifest m = BackupVerifier.mapper().readValue(dir.resolve("manifest.json").toFile(), BackupManifest.class);
    Path dest = Files.createDirectory(tmp.resolve("out"));
    assertTrue(FileArchiver.scan(dir.resolve("files.zip"), m.files(), dest).isEmpty());
    assertTrue(Files.exists(dest.resolve("portadas/sub/b.png")));
    // hash esperado distinto => problema
    var bad = List.of(new BackupManifest.FileEntry("portadas/a.png", 3, "0".repeat(64)));
    assertFalse(FileArchiver.scan(dir.resolve("files.zip"), bad, null).isEmpty());
  }

  @Test
  void validacionDeNombresYDestinos() {
    assertTrue(BackupFormat.isValidCode(ID));
    assertFalse(BackupFormat.isValidCode("../etc"));
    assertFalse(BackupFormat.isValidCode(ID + "/../x"));
    assertFalse(BackupFormat.isValidCode(null));
    assertTrue(PostgresTool.isRestoreTargetName("db_proy_library_restore_ab12cd34"));
    assertFalse(PostgresTool.isRestoreTargetName("db_proy_library"));
    assertFalse(PostgresTool.isRestoreTargetName("x\"; DROP DATABASE y; --_restore_1"));
    assertThrows(BackupException.class,
        () -> PostgresTool.Connection.fromJdbc("jdbc:postgresql://h:5432/db;rm -rf /", "u", "p"));
    var c = PostgresTool.Connection.fromJdbc("jdbc:postgresql://localhost:5433/mi_db?ssl=false", "u", "secreto");
    assertEquals(5433, c.port());
    assertFalse(c.toString().contains("secreto"));
  }

  @Test
  void restoreNuncaPuedeApuntarALaBaseReal() {
    var tool = new PostgresTool(new PostgresTool.Connection("localhost", 5432, "db_restore_x", "u", "p"), "",
        Duration.ofSeconds(5));
    assertThrows(BackupException.class, () -> tool.dropDatabase("db_restore_x"));
    assertThrows(BackupException.class, () -> tool.createDatabase("otra_cosa"));
  }

  @Test
  void procesoColgadoSeTerminaPorTimeout() {
    List<String> command = System.getProperty("os.name").toLowerCase().contains("win")
        ? List.of("ping", "127.0.0.1", "-n", "30")
        : List.of("sleep", "30");

    var e = assertThrows(BackupException.class,
        () -> ProcessRunner.run(
            command,
            Map.of(),
            Duration.ofSeconds(1),
            null,
            null));
    System.out.println("Mensaje recibido: " + e.getMessage());
    assertTrue(e.getMessage().contains("tiempo límite"));
  }

  @Test
  void transicionesDeEstadoSonExplicitas() {
    assertTrue(BackupStatus.QUEUED.canTransitionTo(BackupStatus.IN_PROGRESS));
    assertTrue(BackupStatus.IN_PROGRESS.canTransitionTo(BackupStatus.COMPLETED));
    assertTrue(BackupStatus.COMPLETED.canTransitionTo(BackupStatus.DELETED));
    assertFalse(BackupStatus.QUEUED.canTransitionTo(BackupStatus.COMPLETED)); // no se completa sin ejecutar
    assertFalse(BackupStatus.FAILED.canTransitionTo(BackupStatus.COMPLETED));
    assertFalse(BackupStatus.DELETED.canTransitionTo(BackupStatus.QUEUED));
    assertThrows(IllegalStateException.class, () -> BackupStatus.CANCELLED.transition(BackupStatus.COMPLETED));
  }
}

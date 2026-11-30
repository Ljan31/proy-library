package com.proyecto.fhce.library.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

import com.proyecto.fhce.library.core.BackupManifest.Artifact;
import com.proyecto.fhce.library.core.BackupManifest.Consistency;
import com.proyecto.fhce.library.core.BackupManifest.Database;

/**
 * Genera los artefactos de un backup en un directorio de staging.
 * Orden: dump de BD (snapshot transaccional) → archivos → manifiesto →
 * checksums → verificación.
 */
public class BackupEngine {

  public enum Status {
    COMPLETED, PARTIAL, FAILED
  }

  public record Outcome(Status status, BackupManifest manifest, long totalSize, List<String> problems) {
  }

  private final PostgresTool pg;
  private final String appName;

  public BackupEngine(PostgresTool pg, String appName) {
    this.pg = pg;
    this.appName = appName;
  }

  public Outcome run(String backupId, Path staging, List<FileArchiver.Source> sources, IntConsumer progress) {
    Instant started = Instant.now();
    List<String> problems = new ArrayList<>();
    try {
      Files.createDirectories(staging);
      pg.assertCompatible();
      progress.accept(5);

      // 1) Base de datos
      Path dump = staging.resolve(BackupFormat.DATABASE_FILE);
      Instant dbAt = Instant.now();
      pg.dump(dump);
      int toc = pg.listEntries(dump);
      int tables = pg.tableCount(pg.database());
      progress.accept(45);

      // 2) Archivos (después del dump: el ZIP contiene todo lo que el dump pudo
      // referenciar, salvo borrados)
      Path zip = staging.resolve(BackupFormat.FILES_FILE);
      Instant filesStart = Instant.now();
      FileArchiver.ArchiveResult ar = FileArchiver.archive(sources, zip, dbAt);
      Instant filesEnd = Instant.now();
      problems.addAll(ar.problems());
      progress.accept(75);

      // 3) Manifiesto
      List<Artifact> artifacts = List.of(
          new Artifact(BackupFormat.DATABASE_FILE, Files.size(dump), Hashing.sha256(dump)),
          new Artifact(BackupFormat.FILES_FILE, Files.size(zip), Hashing.sha256(zip)));
      Map<String, String> versions = new LinkedHashMap<>();
      versions.put("pgDump", pg.clientVersion());
      versions.put("pgServer", pg.serverVersion());
      versions.put("java", System.getProperty("java.version"));
      versions.put("application", appName);

      boolean ok = problems.isEmpty();
      BackupManifest manifest = new BackupManifest(BackupFormat.MANIFEST_VERSION, backupId, started.toString(),
          Instant.now().toString(), ok ? "COMPLETED" : "PARTIAL", List.of("DATABASE", "FILES"), artifacts,
          ar.files(), sources.stream().map(FileArchiver.Source::label).toList(),
          new Database(pg.database(), tables, toc), versions,
          new Consistency("DB snapshot (pg_dump, transaccional) seguido de captura de archivos; "
              + "los archivos modificados durante la captura invalidan el backup",
              dbAt.toString(), filesStart.toString(), filesEnd.toString(), ar.newerThanSnapshot()),
          ar.warnings());
      Path mf = staging.resolve(BackupFormat.MANIFEST_FILE);
      BackupVerifier.mapper().writerWithDefaultPrettyPrinter().writeValue(mf.toFile(), manifest);

      // 4) checksums.sha256 (formato compatible con `sha256sum -c`)
      StringBuilder sb = new StringBuilder();
      for (String n : List.of(BackupFormat.DATABASE_FILE, BackupFormat.FILES_FILE, BackupFormat.MANIFEST_FILE)) {
        sb.append(Hashing.sha256(staging.resolve(n))).append("  ").append(n).append('\n');
      }
      Files.writeString(staging.resolve(BackupFormat.CHECKSUMS_FILE), sb.toString());
      progress.accept(90);

      if (!ok) {
        return new Outcome(Status.PARTIAL, manifest, 0, problems);
      }

      // 5) Verificación antes de declarar COMPLETED
      BackupVerifier.Result v = new BackupVerifier(pg).verify(staging, backupId);
      if (!v.ok()) {
        problems.addAll(v.problems());
        return new Outcome(Status.FAILED, manifest, 0, problems);
      }
      long total = 0;
      try (var s = Files.list(staging)) {
        for (Path p : (Iterable<Path>) s::iterator) {
          total += Files.size(p);
        }
      }
      progress.accept(100);
      return new Outcome(Status.COMPLETED, manifest, total, problems);
    } catch (BackupException | IOException e) {
      problems.add(e instanceof BackupException ? e.getMessage() : "Error de E/S durante el backup");
      return new Outcome(Status.FAILED, null, 0, problems);
    }
  }
}

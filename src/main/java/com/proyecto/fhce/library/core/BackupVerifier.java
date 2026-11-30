package com.proyecto.fhce.library.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.fhce.library.core.BackupManifest.Artifact;

/**
 * Verifica la integridad de un backup publicado: checksums, manifiesto, dump y
 * archivos.
 */
public class BackupVerifier {

  public record Result(boolean ok, List<String> problems, BackupManifest manifest) {
  }

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final PostgresTool pg; // puede ser null: omite la inspección con pg_restore --list

  public BackupVerifier(PostgresTool pg) {
    this.pg = pg;
  }

  public static ObjectMapper mapper() {
    return MAPPER;
  }

  public Result verify(Path dir) {
    return verify(dir, dir.getFileName().toString());
  }

  /**
   * @param expectedId identificador que debe declarar el manifiesto (la carpeta
   *                   de staging tiene otro nombre).
   */
  public Result verify(Path dir, String expectedId) {
    List<String> problems = new ArrayList<>();
    BackupManifest manifest = null;
    try {
      Path dump = dir.resolve(BackupFormat.DATABASE_FILE);
      Path zip = dir.resolve(BackupFormat.FILES_FILE);
      Path mf = dir.resolve(BackupFormat.MANIFEST_FILE);
      Path sums = dir.resolve(BackupFormat.CHECKSUMS_FILE);
      for (Path p : List.of(dump, zip, mf, sums)) {
        if (!Files.isRegularFile(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
          problems.add("Falta el artefacto obligatorio: " + p.getFileName());
        }
      }
      if (!problems.isEmpty()) {
        return new Result(false, problems, null);
      }

      // 1) checksums.sha256 contra los archivos reales (incluye manifest.json)
      Map<String, String> declared = parseChecksums(sums);
      for (String name : List.of(BackupFormat.DATABASE_FILE, BackupFormat.FILES_FILE, BackupFormat.MANIFEST_FILE)) {
        String expected = declared.get(name);
        if (expected == null) {
          problems.add("checksums.sha256 no incluye " + name);
        } else if (!expected.equals(Hashing.sha256(dir.resolve(name)))) {
          problems.add("Hash SHA-256 no coincide: " + name);
        }
      }

      // 2) manifiesto
      try {
        manifest = MAPPER.readValue(mf.toFile(), BackupManifest.class);
      } catch (IOException e) {
        problems.add("manifest.json ilegible o inválido");
        return new Result(false, problems, null);
      }
      if (manifest.formatVersion() != BackupFormat.MANIFEST_VERSION) {
        problems.add("Versión de manifiesto no soportada: " + manifest.formatVersion());
      }
      if (!expectedId.equals(manifest.backupId())) {
        problems.add("El identificador del manifiesto no coincide con la carpeta");
      }
      Map<String, Artifact> arts = new HashMap<>();
      manifest.artifacts().forEach(a -> arts.put(a.name(), a));
      for (String name : List.of(BackupFormat.DATABASE_FILE, BackupFormat.FILES_FILE)) {
        Artifact a = arts.get(name);
        if (a == null) {
          problems.add("El manifiesto no declara " + name);
        } else if (a.size() != Files.size(dir.resolve(name))
            || !a.sha256().equals(declared.getOrDefault(name, ""))) {
          problems.add("El manifiesto no coincide con el artefacto: " + name);
        }
      }

      // 3) dump inspeccionable por pg_restore
      if (pg != null && problems.isEmpty()) {
        try {
          int entries = pg.listEntries(dump);
          if (manifest.database() != null && manifest.database().tocEntries() != entries) {
            problems.add("El dump no tiene el número de entradas declarado");
          }
        } catch (BackupException e) {
          problems.add("pg_restore no pudo leer el dump: " + e.getMessage());
        }
      }

      // 4) cada archivo del ZIP contra el manifiesto
      if (problems.isEmpty()) {
        problems.addAll(FileArchiver.scan(zip, manifest.files(), null));
      }
    } catch (IOException e) {
      problems.add("Error de lectura durante la verificación");
    }
    return new Result(problems.isEmpty(), problems, manifest);
  }

  static Map<String, String> parseChecksums(Path file) throws IOException {
    Map<String, String> m = new HashMap<>();
    for (String line : Files.readAllLines(file)) {
      int i = line.indexOf("  ");
      if (i == 64) {
        m.put(line.substring(66), line.substring(0, 64));
      }
    }
    return m;
  }
}

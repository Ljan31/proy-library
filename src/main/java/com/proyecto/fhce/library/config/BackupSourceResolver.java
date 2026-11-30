package com.proyecto.fhce.library.config;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.proyecto.fhce.library.core.BackupException;
import com.proyecto.fhce.library.core.FileArchiver;
import com.proyecto.fhce.library.config.StorageProperties;

/**
 * Determina qué carpetas se respaldan a partir de la configuración REAL de la
 * aplicación
 * (app.storage.tipos.* y app.certificados.ruta-base), más extras opcionales de
 * app.backup.files.directories.
 */
@Component
public class BackupSourceResolver {
  private static final Logger log = LoggerFactory.getLogger(BackupSourceResolver.class);
  private static final Pattern LABEL = Pattern.compile("^[a-z0-9_\\-]{1,50}$");

  private final StorageProperties storage;
  private final BackupProperties props;
  private final String certificadosDir;

  public BackupSourceResolver(StorageProperties storage, BackupProperties props,
      @Value("${app.certificados.ruta-base:}") String certificadosDir) {
    this.storage = storage;
    this.props = props;
    this.certificadosDir = certificadosDir;
  }

  public List<FileArchiver.Source> resolve() {
    Map<String, Path> candidates = new TreeMap<>();
    storage.getTipos().forEach((k, v) -> add(candidates, k.toLowerCase(), v.getRutaBase()));
    add(candidates, "certificados", certificadosDir);
    for (String entry : props.getFiles().getDirectories()) {
      if (entry == null || entry.isBlank()) {
        continue;
      }
      int i = entry.indexOf('=');
      if (i <= 0) {
        throw new BackupException("app.backup.files.directories debe usar el formato etiqueta=ruta");
      }
      add(candidates, entry.substring(0, i).trim().toLowerCase(), entry.substring(i + 1).trim());
    }

    // Quitar duplicados y carpetas anidadas dentro de otra ya incluida (evita
    // archivos repetidos).
    List<Map.Entry<String, Path>> sorted = new ArrayList<>(candidates.entrySet());
    sorted.sort(Comparator.comparingInt(e -> e.getValue().getNameCount()));
    List<FileArchiver.Source> result = new ArrayList<>();
    for (Map.Entry<String, Path> e : sorted) {
      boolean nested = result.stream().anyMatch(r -> e.getValue().startsWith(r.dir()));
      if (nested) {
        log.warn("Directorio '{}' omitido del backup: ya está incluido dentro de otro directorio", e.getKey());
      } else {
        result.add(new FileArchiver.Source(e.getKey(), e.getValue()));
      }
    }
    result.sort(Comparator.comparing(FileArchiver.Source::label));
    return result;
  }

  private void add(Map<String, Path> into, String label, String dir) {
    if (dir == null || dir.isBlank()) {
      return;
    }
    if (!LABEL.matcher(label).matches()) {
      throw new BackupException("Etiqueta de directorio no válida: " + label);
    }
    into.put(label, Path.of(dir).toAbsolutePath().normalize());
  }

  /**
   * Suma de bytes de los archivos regulares de las fuentes (sin seguir enlaces).
   */
  public static long totalBytes(List<FileArchiver.Source> sources) {
    long[] total = { 0 };
    for (FileArchiver.Source s : sources) {
      if (!Files.isDirectory(s.dir(), LinkOption.NOFOLLOW_LINKS)) {
        continue;
      }
      try {
        Files.walkFileTree(s.dir(), new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
            if (a.isRegularFile()) {
              total[0] += a.size();
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path f, IOException e) {
            return FileVisitResult.CONTINUE;
          }
        });
      } catch (IOException ignored) {
        // estimación: se ignora
      }
    }
    return total[0];
  }
}

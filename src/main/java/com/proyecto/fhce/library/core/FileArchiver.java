package com.proyecto.fhce.library.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import com.proyecto.fhce.library.core.BackupManifest.FileEntry;

/**
 * Empaqueta y desempaqueta directorios persistentes en un ZIP con control
 * estricto de rutas:
 * no sigue enlaces simbólicos, rechaza zip-slip y compara hashes contra el
 * manifiesto.
 */
public final class FileArchiver {

  public record Source(String label, Path dir) {
  }

  public record ArchiveResult(List<FileEntry> files, List<String> warnings, List<String> problems,
      int newerThanSnapshot) {
  }

  private FileArchiver() {
  }

  // ----------------------------------------------------------------- archive

  public static ArchiveResult archive(List<Source> sources, Path zipOut, Instant dbSnapshotAt) throws IOException {
    List<FileEntry> files = new ArrayList<>();
    List<String> warnings = new ArrayList<>();
    List<String> problems = new ArrayList<>();
    int[] newer = { 0 };

    try (OutputStream os = Files.newOutputStream(zipOut, StandardOpenOption.CREATE_NEW);
        ZipOutputStream zip = new ZipOutputStream(os)) {
      for (Source s : sources) {
        if (!Files.exists(s.dir(), LinkOption.NOFOLLOW_LINKS)) {
          warnings.add("Directorio fuente inexistente (omitido): " + s.label());
          continue;
        }
        if (Files.isSymbolicLink(s.dir()) || !Files.isDirectory(s.dir(), LinkOption.NOFOLLOW_LINKS)) {
          problems.add("Directorio fuente no válido (enlace simbólico o no es carpeta): " + s.label());
          continue;
        }
        final Path root = s.dir().toRealPath();
        Files.walkFileTree(root, Set.of(), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) {
            if (a.isSymbolicLink()) {
              warnings.add("Enlace simbólico omitido: " + s.label() + "/" + root.relativize(dir));
              return FileVisitResult.SKIP_SUBTREE;
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
            String rel = s.label() + "/" + root.relativize(file).toString().replace('\\', '/');
            if (a.isSymbolicLink() || !a.isRegularFile()) {
              warnings.add((a.isSymbolicLink() ? "Enlace simbólico omitido: " : "Entrada no regular omitida: ") + rel);
              return FileVisitResult.CONTINUE;
            }
            try {
              addFile(zip, file, rel, a, files, problems);
              if (a.lastModifiedTime().toInstant().isAfter(dbSnapshotAt)) {
                newer[0]++;
              }
            } catch (IOException e) {
              problems.add("No se pudo leer: " + rel);
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path file, IOException exc) {
            problems.add("Archivo ilegible: " + s.label() + "/" + root.relativize(file));
            return FileVisitResult.CONTINUE;
          }
        });
      }
    }
    return new ArchiveResult(files, warnings, problems, newer[0]);
  }

  private static void addFile(ZipOutputStream zip, Path file, String entryName, BasicFileAttributes before,
      List<FileEntry> out, List<String> problems) throws IOException {
    MessageDigest md = Hashing.sha256();
    long copied = 0;
    ZipEntry e = new ZipEntry(entryName);
    e.setLastModifiedTime(before.lastModifiedTime());
    zip.putNextEntry(e);
    try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) > 0) {
        md.update(buf, 0, n);
        zip.write(buf, 0, n);
        copied += n;
      }
    }
    zip.closeEntry();
    BasicFileAttributes after = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    if (after.size() != copied || !after.lastModifiedTime().equals(before.lastModifiedTime())) {
      problems.add("Modificado durante la captura: " + entryName);
    }
    out.add(new FileEntry(entryName, copied, Hashing.hex(md)));
  }

  // ----------------------------------------------------------------- scan /
  // extract

  /**
   * Recorre el ZIP validando cada entrada contra el manifiesto. Si {@code dest}
   * no es null, extrae allí
   * (CREATE_NEW: nunca sobrescribe). Devuelve la lista de problemas; vacía =
   * correcto.
   */
  public static List<String> scan(Path zipFile, List<FileEntry> expected, Path dest) throws IOException {
    List<String> problems = new ArrayList<>();
    Map<String, FileEntry> byName = new java.util.HashMap<>();
    for (FileEntry f : expected) {
      byName.put(f.path(), f);
    }
    Set<String> seen = new HashSet<>();
    Path destRoot = dest == null ? null : dest.toAbsolutePath().normalize();

    try (InputStream is = Files.newInputStream(zipFile); ZipInputStream zip = new ZipInputStream(is)) {
      ZipEntry e;
      while ((e = zip.getNextEntry()) != null) {
        String name = e.getName();
        if (!isSafeEntryName(name)) {
          problems.add("Entrada con ruta peligrosa rechazada");
          continue;
        }
        if (e.isDirectory()) {
          continue;
        }
        FileEntry exp = byName.get(name);
        if (exp == null) {
          problems.add("Entrada no declarada en el manifiesto: " + name);
          continue;
        }
        if (!seen.add(name)) {
          problems.add("Entrada duplicada: " + name);
          continue;
        }
        Path target = null;
        OutputStream out = null;
        if (destRoot != null) {
          target = destRoot.resolve(name).normalize();
          if (!target.startsWith(destRoot)) {
            problems.add("Ruta fuera del destino rechazada");
            continue;
          }
          Files.createDirectories(target.getParent());
          out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW);
        }
        try {
          MessageDigest md = Hashing.sha256();
          long total = 0;
          byte[] buf = new byte[64 * 1024];
          int n;
          while ((n = zip.read(buf)) > 0) {
            total += n;
            if (total > exp.size()) { // protección contra zip-bomb / archivo manipulado
              break;
            }
            md.update(buf, 0, n);
            if (out != null) {
              out.write(buf, 0, n);
            }
          }
          if (total != exp.size() || !Hashing.hex(md).equals(exp.sha256())) {
            problems.add("Hash o tamaño no coincide: " + name);
          }
        } finally {
          if (out != null) {
            out.close();
          }
        }
      }
    }
    for (FileEntry f : expected) {
      if (!seen.contains(f.path())) {
        problems.add("Falta en el ZIP: " + f.path());
      }
    }
    return problems;
  }

  /**
   * Rechaza rutas absolutas, traversal, letras de unidad, backslashes y nombres
   * vacíos.
   */
  public static boolean isSafeEntryName(String name) {
    if (name == null || name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.contains("\0")
        || name.contains(":")) {
      return false;
    }
    for (String part : name.split("/", -1)) {
      if (part.equals("..") || part.equals(".")) {
        return false;
      }
      if (part.isEmpty() && !name.endsWith("/")) {
        return false;
      }
    }
    return true;
  }
}

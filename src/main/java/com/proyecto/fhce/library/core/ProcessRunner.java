package com.proyecto.fhce.library.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Ejecuta procesos externos SIN shell: argumentos separados, credenciales solo
 * por variables de entorno
 * del proceso hijo, timeout con terminación forzada y salida acotada.
 */
public final class ProcessRunner {
  private static final int MAX_CAPTURE = 64 * 1024;

  public record Result(int exitCode, String stdout, String stderr) {
  }

  private ProcessRunner() {
  }

  public static Result run(List<String> command, Map<String, String> env, Duration timeout,
      Path stdoutTo, String secretToMask) {
    Path errFile = null;
    Path outFile = null;
    try {
      errFile = Files.createTempFile("bk-err-", ".log");
      outFile = stdoutTo != null ? stdoutTo : Files.createTempFile("bk-out-", ".log");
      ProcessBuilder pb = new ProcessBuilder(command);
      pb.environment().putAll(env);
      pb.redirectInput(ProcessBuilder.Redirect.from(
          new java.io.File(
              System.getProperty("os.name").toLowerCase().contains("win")
                  ? "NUL"
                  : "/dev/null")));
      pb.redirectOutput(outFile.toFile());
      pb.redirectError(errFile.toFile());
      Process p = pb.start();
      if (!p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
        p.descendants().forEach(ProcessHandle::destroyForcibly);
        p.destroyForcibly();
        throw new BackupException("El proceso externo excedió el tiempo límite de " + timeout.toSeconds() + "s");
      }
      String stdout = stdoutTo != null ? "" : tail(outFile);
      return new Result(p.exitValue(), stdout, mask(tail(errFile), secretToMask));
    } catch (IOException e) {
      throw new BackupException("No se pudo ejecutar el proceso externo: " + command.get(0), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new BackupException("Proceso externo interrumpido", e);
    } finally {
      deleteQuietly(errFile);
      if (stdoutTo == null) {
        deleteQuietly(outFile);
      }
    }
  }

  private static String tail(Path f) throws IOException {
    long size = Files.size(f);
    try (var ch = Files.newByteChannel(f)) {
      long start = Math.max(0, size - MAX_CAPTURE);
      ch.position(start);
      var buf = java.nio.ByteBuffer.allocate((int) (size - start));
      while (buf.hasRemaining() && ch.read(buf) > 0) {
        // leer hasta llenar
      }
      return new String(buf.array(), 0, buf.position(), StandardCharsets.UTF_8).trim();
    }
  }

  private static String mask(String s, String secret) {
    return (secret == null || secret.isBlank()) ? s : s.replace(secret, "****");
  }

  private static void deleteQuietly(Path p) {
    if (p != null) {
      try {
        Files.deleteIfExists(p);
      } catch (IOException ignored) {
        // limpieza best-effort
      }
    }
  }
}

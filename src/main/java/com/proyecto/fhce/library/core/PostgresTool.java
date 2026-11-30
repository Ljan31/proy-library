package com.proyecto.fhce.library.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Envoltorio de pg_dump / pg_restore / psql. Nunca construye comandos de shell.
 */
public class PostgresTool {

  public record Connection(String host, int port, String database, String user, String password) {
    private static final Pattern URL = Pattern.compile("^jdbc:postgresql://([^/:?]+)(?::(\\d+))?/([^?]+)(?:\\?.*)?$");

    public static Connection fromJdbc(String jdbcUrl, String user, String password) {
      Matcher m = jdbcUrl == null ? null : URL.matcher(jdbcUrl.trim());
      if (m == null || !m.matches()) {
        throw new BackupException("spring.datasource.url no tiene el formato jdbc:postgresql://host[:puerto]/base");
      }
      Connection c = new Connection(m.group(1), m.group(2) == null ? 5432 : Integer.parseInt(m.group(2)),
          m.group(3), user, password);
      c.validate();
      return c;
    }

    void validate() {
      if (!BackupFormat.HOST_PATTERN.matcher(host).matches()
          || !BackupFormat.DB_NAME_PATTERN.matcher(database).matches()
          || user == null || !BackupFormat.HOST_PATTERN.matcher(user).matches()) {
        throw new BackupException("Parámetros de conexión PostgreSQL no válidos para el módulo de backup");
      }
    }

    @Override
    public String toString() { // nunca imprime la contraseña
      return user + "@" + host + ":" + port + "/" + database;
    }
  }

  private final Connection conn;
  private final String binDir;
  private final Duration timeout;

  public PostgresTool(Connection conn, String binDir, Duration timeout) {
    this.conn = conn;
    this.binDir = binDir == null ? "" : binDir.trim();
    this.timeout = timeout;
  }

  public String database() {
    return conn.database();
  }

  private String bin(String name) {
    return binDir.isEmpty() ? name : Path.of(binDir, name).toString();
  }

  private Map<String, String> env() {
    return Map.of("PGPASSWORD", conn.password() == null ? "" : conn.password(), "PGCONNECT_TIMEOUT", "10");
  }

  private List<String> common(String tool, String db) {
    List<String> c = new ArrayList<>();
    c.add(bin(tool));
    c.add("--host=" + conn.host());
    c.add("--port=" + conn.port());
    c.add("--username=" + conn.user());
    c.add("--no-password");
    if (db != null) {
      c.add("--dbname=" + db);
    }
    return c;
  }

  private ProcessRunner.Result exec(List<String> cmd, Path stdoutTo) {
    return ProcessRunner.run(cmd, env(), timeout, stdoutTo, conn.password());
  }

  private void ok(ProcessRunner.Result r, String what) {
    if (r.exitCode() != 0) {
      throw new BackupException(what + " falló (código " + r.exitCode() + "): " + firstLine(r.stderr()));
    }
  }

  private static String firstLine(String s) {
    String t = s == null ? "" : s.strip();
    int i = t.indexOf('\n');
    String line = i < 0 ? t : t.substring(0, i);
    return line.length() > 300 ? line.substring(0, 300) : line;
  }

  // ---- versiones -------------------------------------------------------

  public String clientVersion() {
    ProcessRunner.Result r = exec(List.of(bin("pg_dump"), "--version"), null);
    ok(r, "pg_dump --version");
    return r.stdout().trim();
  }

  public String serverVersion() {
    return scalar(conn.database(), "SHOW server_version");
  }

  /** pg_dump no puede respaldar un servidor de versión mayor que la suya. */
  public void assertCompatible() {
    Matcher cm = Pattern.compile("\\(PostgreSQL\\)\\s+(\\d+)").matcher(clientVersion());
    int client = cm.find() ? Integer.parseInt(cm.group(1)) : -1;
    int server = major(serverVersion());
    if (client < server) {
      throw new BackupException("pg_dump (v" + client + ") es más antiguo que el servidor PostgreSQL (v" + server
          + "). Instale postgresql-client-" + server);
    }
  }

  private static int major(String v) {
    Matcher m = Pattern.compile("(\\d+)").matcher(v);
    return m.find() ? Integer.parseInt(m.group(1)) : -1;
  }

  // ---- backup ----------------------------------------------------------

  public void dump(Path out) {
    List<String> cmd = common("pg_dump", conn.database());
    cmd.add("--format=custom");
    cmd.add("--compress=6");
    cmd.add("--file=" + out);
    ok(exec(cmd, null), "pg_dump");
  }

  /** Número de entradas del TOC; falla si el archivo no es un dump válido. */
  public int listEntries(Path dump) {
    List<String> cmd = List.of(bin("pg_restore"), "--list", dump.toString());
    ProcessRunner.Result r = exec(cmd, null);
    ok(r, "pg_restore --list");
    return (int) r.stdout().lines().filter(l -> !l.isBlank() && !l.startsWith(";")).count();
  }

  public long databaseSize(String db) {
    return Long.parseLong(scalar(db, "SELECT pg_database_size(current_database())"));
  }

  public int tableCount(String db) {
    return Integer.parseInt(scalar(db, "SELECT count(*) FROM information_schema.tables "
        + "WHERE table_type='BASE TABLE' AND table_schema NOT IN ('pg_catalog','information_schema')"));
  }

  // ---- restore aislado -------------------------------------------------

  public static boolean isRestoreTargetName(String name) {
    return name != null && BackupFormat.DB_NAME_PATTERN.matcher(name).matches() && name.contains("_restore_");
  }

  public void createDatabase(String name) {
    requireRestoreTarget(name);
    // CREATE DATABASE no admite parámetros; el nombre ya fue validado por regex
    // estricta.
    ok(exec(psql(conn.database(), "CREATE DATABASE \"" + name + "\""), null), "CREATE DATABASE");
  }

  public void dropDatabase(String name) {
    requireRestoreTarget(name);
    ok(exec(psql(conn.database(), "DROP DATABASE IF EXISTS \"" + name + "\" WITH (FORCE)"), null), "DROP DATABASE");
  }

  public void restoreInto(Path dump, String targetDb) {
    requireRestoreTarget(targetDb);
    List<String> cmd = common("pg_restore", targetDb);
    cmd.add("--exit-on-error");
    cmd.add("--single-transaction");
    cmd.add("--no-owner");
    cmd.add("--no-privileges");
    cmd.add(dump.toString());
    ok(exec(cmd, null), "pg_restore");
  }

  private void requireRestoreTarget(String name) {
    if (!isRestoreTargetName(name) || name.equals(conn.database())) {
      throw new BackupException("Destino de restauración no autorizado");
    }
  }

  private List<String> psql(String db, String sql) {
    List<String> c = common("psql", db);
    c.add("-v");
    c.add("ON_ERROR_STOP=1");
    c.add("--no-psqlrc");
    c.add("--tuples-only");
    c.add("--no-align");
    c.add("--command=" + sql);
    return c;
  }

  private String scalar(String db, String sql) {
    ProcessRunner.Result r = exec(psql(db, sql), null);
    ok(r, "psql");
    return r.stdout().trim();
  }
}

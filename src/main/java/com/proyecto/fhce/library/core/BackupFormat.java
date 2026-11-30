package com.proyecto.fhce.library.core;

import java.util.regex.Pattern;

/** Constantes del formato de un backup en disco. */
public final class BackupFormat {
  private BackupFormat() {
  }

  public static final int MANIFEST_VERSION = 1;
  public static final String DATABASE_FILE = "database.dump";
  public static final String FILES_FILE = "files.zip";
  public static final String MANIFEST_FILE = "manifest.json";
  public static final String CHECKSUMS_FILE = "checksums.sha256";

  /**
   * Código de backup generado por el servidor. Único formato aceptado como nombre
   * de carpeta.
   */
  public static final Pattern CODE_PATTERN = Pattern.compile("^backup-\\d{8}-\\d{6}-[a-f0-9]{4}$");
  /** Nombre de base de datos aceptado para comandos PostgreSQL. */
  public static final Pattern DB_NAME_PATTERN = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,62}$");
  public static final Pattern HOST_PATTERN = Pattern.compile("^[A-Za-z0-9_][A-Za-z0-9_.\\-]{0,252}$");

  public static boolean isValidCode(String code) {
    return code != null && CODE_PATTERN.matcher(code).matches();
  }
}

package com.proyecto.fhce.library.core;

/**
 * Error controlado del módulo. El mensaje es seguro para mostrar al cliente
 * (sin rutas ni credenciales).
 */
public class BackupException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  public BackupException(String message) {
    super(message);
  }

  public BackupException(String message, Throwable cause) {
    super(message, cause);
  }
}

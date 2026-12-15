package com.proyecto.fhce.library.services.library.storage;

/**
 * Almacén remoto de archivos (hoy: Cloudinary). StorageService solo conoce esta
 * interfaz,
 * de modo que otro proveedor (S3, etc.) pueda sustituirlo sin tocar a los
 * servicios de negocio.
 */
public interface RemoteFileStore {

  /**
   * Sube el contenido y devuelve la URL pública HTTPS definitiva del archivo.
   *
   * @param publicId     identificador completo, p. ej. {@code sigeb/logos/<uuid>}
   * @param resourceType {@code "image"} o {@code "raw"}
   */
  String upload(byte[] content, String publicId, String resourceType);

  /**
   * Elimina el archivo. Devuelve normalmente si ya no existía. Lanza
   * RuntimeException si falla.
   */
  void delete(String publicId, String resourceType);
}

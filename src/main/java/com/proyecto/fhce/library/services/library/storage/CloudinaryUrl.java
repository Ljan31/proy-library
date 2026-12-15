package com.proyecto.fhce.library.services.library.storage;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Construcción y análisis de identificadores/URLs de Cloudinary. Sin
 * dependencias: se prueba de forma aislada.
 *
 * URL pública:
 * https://res.cloudinary.com/{cloud}/{image|raw}/upload/[v123/]{public_id}[.ext]
 * - image: el public_id NO incluye la extensión (aparece solo en la URL).
 * - raw: el public_id SÍ incluye la extensión.
 */
public final class CloudinaryUrl {

  public static final String HOST = "res.cloudinary.com";
  private static final String PREFIX = "https://" + HOST + "/";
  private static final Pattern VERSION = Pattern.compile("^v\\d+$");
  private static final Pattern EXT = Pattern.compile("\\.[a-z0-9]{1,10}");
  private static final Pattern FOLDER = Pattern.compile("^[A-Za-z0-9_\\-]+(/[A-Za-z0-9_\\-]+)*$");

  private CloudinaryUrl() {
  }

  /**
   * @param fileName último segmento de la URL (con extensión), útil para nombrar
   *                 descargas.
   */
  public record Ref(String cloudName, String resourceType, String publicId, String fileName) {

    /**
     * Carpeta del tipo de archivo (penúltimo segmento del public_id), p. ej.
     * "logos".
     */
    public String tipoSegment() {
      String[] parts = publicId.split("/");
      return parts.length >= 2 ? parts[parts.length - 2] : "";
    }
  }

  public static boolean isCloudinaryUrl(String url) {
    return url != null && url.startsWith(PREFIX);
  }

  /**
   * Solo reconoce archivos públicos (type=upload) generados por esta aplicación;
   * cualquier otra cosa → vacío.
   */
  public static Optional<Ref> parse(String url) {
    if (!isCloudinaryUrl(url)) {
      return Optional.empty();
    }
    String path;
    try {
      path = new URI(url).getPath(); // ya decodificado
    } catch (URISyntaxException e) {
      return Optional.empty();
    }
    if (path == null) {
      return Optional.empty();
    }
    String[] seg = path.split("/");
    // seg[0] = "" (path empieza con /), cloud, resourceType, deliveryType, [vNNN],
    // ...publicId
    if (seg.length < 5 || !seg[0].isEmpty()) {
      return Optional.empty();
    }
    String cloud = seg[1];
    String resourceType = seg[2];
    if (!("image".equals(resourceType) || "raw".equals(resourceType)) || !"upload".equals(seg[3])) {
      return Optional.empty();
    }
    int start = 4;
    if (VERSION.matcher(seg[start]).matches()) {
      start++;
    }
    List<String> parts = new ArrayList<>();
    for (int i = start; i < seg.length; i++) {
      String s = seg[i];
      if (s.isEmpty() || s.equals(".") || s.equals("..") || s.contains("\\")) {
        return Optional.empty();
      }
      parts.add(s);
    }
    if (parts.isEmpty()) {
      return Optional.empty();
    }
    String fileName = parts.get(parts.size() - 1);
    if ("image".equals(resourceType)) {
      int dot = fileName.lastIndexOf('.');
      if (dot > 0) {
        parts.set(parts.size() - 1, fileName.substring(0, dot));
      }
    }
    return Optional.of(new Ref(cloud, resourceType, String.join("/", parts), fileName));
  }

  /** Imágenes → "image"; cualquier otro contenido (PDF, DOCX…) → "raw". */
  public static String resourceTypeFor(String contentType) {
    return contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("image/") ? "image" : "raw";
  }

  /** Extensión segura (.pdf, .docx…). Nunca devuelve caracteres de ruta. */
  public static String safeExtension(String originalName, String contentType) {
    if (originalName != null) {
      int i = originalName.lastIndexOf('.');
      if (i >= 0) {
        String e = originalName.substring(i).toLowerCase(Locale.ROOT);
        if (EXT.matcher(e).matches()) {
          return e;
        }
      }
    }
    if (contentType == null) {
      return "";
    }
    return switch (contentType.toLowerCase(Locale.ROOT)) {
      case "application/pdf" -> ".pdf";
      case "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> ".docx";
      case "image/png" -> ".png";
      case "image/jpeg", "image/jpg" -> ".jpg";
      case "image/webp" -> ".webp";
      default -> "";
    };
  }

  /**
   * Valida y normaliza la carpeta raíz. Vacío = sin carpeta. Lanza
   * IllegalArgumentException si es inválida.
   */
  public static String normalizeFolder(String folder) {
    String f = folder == null ? "" : folder.trim();
    while (f.startsWith("/")) {
      f = f.substring(1);
    }
    while (f.endsWith("/")) {
      f = f.substring(0, f.length() - 1);
    }
    if (f.isEmpty()) {
      return "";
    }
    if (f.length() > 50 || !FOLDER.matcher(f).matches()) {
      throw new IllegalArgumentException(
          "app.storage.cloudinary.folder no válida: use letras, números, '_' y '-' separados por '/' (máx. 50)");
    }
    return f;
  }

  /** public_id = [carpeta/]tipo/uuid[.ext solo si raw]. */
  public static String publicId(String folder, String tipoKey, String id, String ext, String resourceType) {
    String f = normalizeFolder(folder);
    return (f.isEmpty() ? "" : f + "/") + tipoKey + "/" + id + ("raw".equals(resourceType) ? ext : "");
  }
}

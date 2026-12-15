package com.proyecto.fhce.library.services.library;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.proyecto.fhce.library.config.StorageProperties;
import com.proyecto.fhce.library.enums.TipoArchivo;
import com.proyecto.fhce.library.exception.ResourceNotFoundException;
import com.proyecto.fhce.library.services.library.storage.CloudinaryUrl;
import com.proyecto.fhce.library.services.library.storage.FileDownloader;
import com.proyecto.fhce.library.services.library.storage.HttpFileDownloader;
import com.proyecto.fhce.library.services.library.storage.RemoteFileStore;

@Service
public class StorageService {
  private static final Logger log = LoggerFactory.getLogger(StorageService.class);

  private final StorageProperties properties;
  /**
   * Vacío cuando app.storage.cloudinary.enabled=false: todo se guarda en disco,
   * como siempre.
   */
  private final Optional<RemoteFileStore> remote;
  private final FileDownloader downloader;

  @Autowired
  public StorageService(StorageProperties properties, Optional<RemoteFileStore> remote) {
    this(properties, remote, HttpFileDownloader.forCloudinary(properties.getCloudinary().getMaxDownloadMb()));
  }

  public StorageService(StorageProperties properties, Optional<RemoteFileStore> remote,
      FileDownloader downloader) {
    this.properties = properties;
    this.remote = remote;
    this.downloader = downloader;
  }

  public String guardar(TipoArchivo tipo, MultipartFile archivo) {
    StorageProperties.TipoStorage config = obtenerConfig(tipo);

    validarArchivo(archivo, tipo);

    if (usaRemoto(tipo)) {
      return guardarRemoto(tipo, archivo);
    }

    Path rutaBase = Paths.get(config.getRutaBase()).toAbsolutePath().normalize();
    crearDirectorioSiNoExiste(rutaBase);

    String nombreFinal = generarNombre(archivo.getOriginalFilename());
    Path destino = rutaBase.resolve(nombreFinal);

    try {
      Files.copy(archivo.getInputStream(), destino, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      throw new RuntimeException("Error al guardar archivo", e);
    }

    return config.getUrlBase() + "/" + nombreFinal;
  }

  private StorageProperties.TipoStorage obtenerConfig(TipoArchivo tipo) {
    String clave = tipo.name().toLowerCase();
    StorageProperties.TipoStorage config = properties.getTipos().get(clave);
    if (config == null) {
      throw new RuntimeException("Tipo de storage no configurado: " + tipo);
    }
    return config;
  }

  private void crearDirectorioSiNoExiste(Path ruta) {
    try {
      Files.createDirectories(ruta);
    } catch (IOException e) {
      throw new RuntimeException("No se pudo crear el directorio", e);
    }
  }

  private void validarArchivo(MultipartFile archivo, TipoArchivo tipo) {
    if (archivo == null || archivo.isEmpty()) {
      throw new RuntimeException("Archivo vacío");
    }

    String contentType = archivo.getContentType();

    switch (tipo) {
      case PORTADAS:
      case LOGOS:
        if (contentType == null || !contentType.startsWith("image/")) {
          throw new RuntimeException("Debe ser una imagen");
        }
        break;

      case PDFS:
        if (contentType == null || !contentType.equals("application/pdf")) {
          throw new RuntimeException("Debe ser un PDF");
        }
        break;

      case RESPALDOS_ENCARGADOS:

        boolean esPdf = contentType != null &&
            contentType.equals("application/pdf");

        boolean esImagen = contentType != null &&
            contentType.startsWith("image/");

        if (!esPdf && !esImagen) {
          throw new RuntimeException(
              "El respaldo debe ser PDF o imagen");
        }

        break;
      case PLANTILLAS_CERTIFICADO: // ← nuevo case
        boolean esDocx = contentType != null && (contentType.equals("application/vnd.openxmlformats-officedocument" +
            ".wordprocessingml.document") ||
            contentType.equals("application/octet-stream") // algunos OS lo envían así
        );
        // doble check por extensión, el content-type de .docx varía por OS
        String nombre = archivo.getOriginalFilename() != null
            ? archivo.getOriginalFilename()
            : "";
        if (!esDocx && !nombre.toLowerCase().endsWith(".docx"))
          throw new RuntimeException("La plantilla debe ser un archivo .docx");

        break;
      case FIRMAS_CERTIFICADO, SELLOS_CERTIFICADO:
        boolean esImagenC = contentType != null && (contentType.equals("image/png") ||
            contentType.equals("image/jpeg") ||
            contentType.equals("image/jpg") ||
            contentType.equals("image/webp"));
        if (!esImagenC)
          throw new RuntimeException("La imagen debe ser PNG, JPG o WEBP");
        if (archivo.getSize() > 2 * 1024 * 1024)
          throw new RuntimeException("La imagen no puede superar 2 MB");

        break;
    }
  }

  public void eliminar(String urlRelativa, TipoArchivo tipo) {
    if (urlRelativa == null || urlRelativa.isBlank())
      return;

    // Archivos ya guardados en Cloudinary (URL absoluta). Los antiguos en disco
    // siguen la ruta de siempre.
    if (CloudinaryUrl.isCloudinaryUrl(urlRelativa)) {
      eliminarRemoto(urlRelativa, tipo);
      return;
    }

    StorageProperties.TipoStorage config = obtenerConfig(tipo);

    if (!urlRelativa.startsWith(config.getUrlBase()))
      return;

    String nombreArchivo = urlRelativa.substring(config.getUrlBase().length() + 1);
    Path rutaBase = Paths.get(config.getRutaBase()).toAbsolutePath().normalize();
    Path archivo = rutaBase.resolve(nombreArchivo);
    // Evitar rutas fuera del directorio permitido
    if (!archivo.startsWith(rutaBase)) {
      throw new IllegalArgumentException("Ruta de archivo no válida");
    }
    try {
      Files.deleteIfExists(archivo);
    } catch (IOException e) {
      throw new RuntimeException(
          "No se pudo eliminar el archivo anterior", e);
    }
  }

  private String generarNombre(String nombreOriginal) {
    String extension = "";
    if (nombreOriginal != null && nombreOriginal.contains(".")) {
      extension = nombreOriginal.substring(nombreOriginal.lastIndexOf(".")).toLowerCase();
    }
    return UUID.randomUUID().toString() + extension;
  }

  /**
   * Carga un archivo almacenado como bytes en memoria, sin exponerlo por URL.
   * Usado para leer plantillas .docx antes de procesar.
   *
   * @param urlRelativa la URL relativa devuelta por guardar(), ej:
   *                    /plantillas_certificado/uuid.docx
   * @param tipo        tipo de archivo para resolver la ruta base
   */
  public byte[] cargarEnMemoria(String urlRelativa, TipoArchivo tipo) {
    if (CloudinaryUrl.isCloudinaryUrl(urlRelativa)) {
      return descargarRemoto(urlRelativa, tipo);
    }

    StorageProperties.TipoStorage config = obtenerConfig(tipo);

    if (!urlRelativa.startsWith(config.getUrlBase()))
      throw new RuntimeException("URL no corresponde al tipo: " + tipo);

    String nombreArchivo = urlRelativa.substring(config.getUrlBase().length() + 1);

    Path rutaBase = Paths.get(config.getRutaBase()).toAbsolutePath().normalize();
    Path archivo = rutaBase.resolve(nombreArchivo).normalize();

    // Seguridad: evitar path traversal
    if (!archivo.startsWith(rutaBase))
      throw new RuntimeException("Acceso no permitido a la ruta solicitada");

    try {
      return Files.readAllBytes(archivo);
    } catch (IOException e) {
      throw new RuntimeException("No se pudo leer el archivo: " + urlRelativa, e);
    }
  }

  public Resource cargarComoResource(String urlRelativa, TipoArchivo tipo) {
    StorageProperties.TipoStorage config = obtenerConfig(tipo);

    if (urlRelativa == null || urlRelativa.isBlank()) {
      throw new RuntimeException("La URL del archivo está vacía");
    }

    if (CloudinaryUrl.isCloudinaryUrl(urlRelativa)) {
      return resourceRemoto(urlRelativa, tipo);
    }

    String urlBase = config.getUrlBase();

    if (!urlRelativa.startsWith(urlBase + "/")) {
      throw new RuntimeException(
          "URL no corresponde al tipo de archivo: " + tipo);
    }

    String nombreArchivo = urlRelativa.substring((urlBase + "/").length());

    Path rutaBase = Paths.get(config.getRutaBase())
        .toAbsolutePath()
        .normalize();

    Path archivo = rutaBase
        .resolve(nombreArchivo)
        .normalize();

    // Seguridad contra path traversal
    if (!archivo.startsWith(rutaBase)) {
      throw new RuntimeException(
          "Acceso no permitido a la ruta solicitada");
    }

    if (!Files.exists(archivo) || !Files.isReadable(archivo)) {
      throw new ResourceNotFoundException(
          "Archivo no encontrado: " + urlRelativa);
    }

    try {
      return new UrlResource(archivo.toUri());
    } catch (MalformedURLException e) {
      throw new RuntimeException(
          "No se pudo crear el recurso: " + urlRelativa,
          e);
    }
  }

  // ── Almacenamiento remoto (Cloudinary, opcional) ──────────────────────────

  private boolean usaRemoto(TipoArchivo tipo) {
    return remote.isPresent() && properties.getCloudinary().isEnabled()
        && properties.getCloudinary().incluye(tipo.name().toLowerCase());
  }

  private String guardarRemoto(TipoArchivo tipo, MultipartFile archivo) {
    String clave = tipo.name().toLowerCase();
    String recurso = CloudinaryUrl.resourceTypeFor(archivo.getContentType());
    String ext = CloudinaryUrl.safeExtension(archivo.getOriginalFilename(), archivo.getContentType());
    String publicId = CloudinaryUrl.publicId(properties.getCloudinary().getFolder(), clave,
        UUID.randomUUID().toString(), ext, recurso);

    byte[] contenido;
    try {
      contenido = archivo.getBytes();
    } catch (IOException e) {
      throw new RuntimeException("Error al guardar archivo", e);
    }

    String url = remote.get().upload(contenido, publicId, recurso);
    if (!CloudinaryUrl.isCloudinaryUrl(url)) {
      throw new RuntimeException("El almacenamiento remoto devolvió una URL no válida");
    }
    return url;
  }

  /**
   * Mismo criterio que el almacenamiento local: una URL de otro tipo se ignora
   * sin error.
   */
  private void eliminarRemoto(String url, TipoArchivo tipo) {
    Optional<CloudinaryUrl.Ref> ref = CloudinaryUrl.parse(url);
    if (ref.isEmpty() || !tipo.name().toLowerCase().equals(ref.get().tipoSegment())) {
      return;
    }
    if (remote.isEmpty()) {
      log.warn("No se eliminó el archivo remoto de tipo {}: Cloudinary está deshabilitado (queda huérfano)", tipo);
      return;
    }
    try {
      remote.get().delete(ref.get().publicId(), ref.get().resourceType());
    } catch (RuntimeException e) {
      // Un fallo de red al borrar no debe romper la operación de negocio ya
      // realizada.
      log.warn("No se pudo eliminar el archivo remoto de tipo {}: {}", tipo, e.getMessage());
    }
  }

  private CloudinaryUrl.Ref referenciaRemota(String url, TipoArchivo tipo) {
    return CloudinaryUrl.parse(url)
        .filter(r -> tipo.name().toLowerCase().equals(r.tipoSegment()))
        .orElseThrow(() -> new RuntimeException("URL no corresponde al tipo: " + tipo));
  }

  private byte[] descargarRemoto(String url, TipoArchivo tipo) {
    referenciaRemota(url, tipo);
    try {
      return downloader.download(url);
    } catch (IOException e) {
      throw new RuntimeException("No se pudo leer el archivo: " + url, e);
    }
  }

  private Resource resourceRemoto(String url, TipoArchivo tipo) {
    CloudinaryUrl.Ref ref = referenciaRemota(url, tipo);
    byte[] contenido;
    try {
      contenido = downloader.download(url);
    } catch (HttpFileDownloader.NotFound e) {
      throw new ResourceNotFoundException("Archivo no encontrado: " + url);
    } catch (IOException e) {
      throw new RuntimeException("No se pudo crear el recurso: " + url, e);
    }
    final String nombre = ref.fileName();
    return new ByteArrayResource(contenido) {
      @Override
      public String getFilename() {
        return nombre;
      }
    };
  }
}

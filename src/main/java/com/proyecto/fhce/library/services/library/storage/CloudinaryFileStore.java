package com.proyecto.fhce.library.services.library.storage;

import java.io.IOException;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.proyecto.fhce.library.config.StorageProperties;

/**
 * Adaptador de Cloudinary. Solo existe como bean si
 * app.storage.cloudinary.enabled=true;
 * con la propiedad en false la aplicación se comporta exactamente como antes
 * (disco local).
 * Falla al arrancar si faltan credenciales, en lugar de fallar en la primera
 * subida.
 */
@Component
@ConditionalOnProperty(prefix = "app.storage.cloudinary", name = "enabled", havingValue = "true")
public class CloudinaryFileStore implements RemoteFileStore {
  private static final Logger log = LoggerFactory.getLogger(CloudinaryFileStore.class);

  private final Cloudinary cloudinary;

  public CloudinaryFileStore(StorageProperties props) {
    StorageProperties.CloudinaryConfig c = props.getCloudinary();
    require(c.getCloudName(), "app.storage.cloudinary.cloud-name (CLOUDINARY_CLOUD_NAME)");
    require(c.getApiKey(), "app.storage.cloudinary.api-key (CLOUDINARY_API_KEY)");
    require(c.getApiSecret(), "app.storage.cloudinary.api-secret (CLOUDINARY_API_SECRET)");
    CloudinaryUrl.normalizeFolder(c.getFolder()); // lanza si la carpeta es inválida

    this.cloudinary = new Cloudinary(ObjectUtils.asMap(
        "cloud_name", c.getCloudName().trim(),
        "api_key", c.getApiKey().trim(),
        "api_secret", c.getApiSecret().trim(),
        "secure", true));
    log.info("Almacenamiento Cloudinary habilitado (cloud '{}', carpeta '{}', tipos: {})", c.getCloudName().trim(),
        c.getFolder(), c.getTipos().isEmpty() ? "todos" : c.getTipos());
  }

  private static void require(String value, String property) {
    if (value == null || value.isBlank()) {
      throw new IllegalStateException(
          "Cloudinary está habilitado pero falta la propiedad " + property + ". "
              + "Defina las variables de entorno o deshabilite con app.storage.cloudinary.enabled=false");
    }
  }

  @Override
  public String upload(byte[] content, String publicId, String resourceType) {
    try {
      Map<?, ?> result = cloudinary.uploader().upload(content, ObjectUtils.asMap(
          "public_id", publicId,
          "resource_type", resourceType,
          "type", "upload",
          "overwrite", false,
          "use_filename", false,
          "unique_filename", false));
      Object url = result.get("secure_url");
      if (!(url instanceof String s) || s.isBlank()) {
        throw new IllegalStateException("Cloudinary no devolvió la URL del archivo");
      }
      return s;
    } catch (IOException e) {
      // El mensaje del SDK no contiene credenciales; aun así no se registra el objeto
      // de configuración.
      throw new IllegalStateException("No se pudo subir el archivo a Cloudinary: " + e.getMessage(), e);
    }
  }

  @Override
  public void delete(String publicId, String resourceType) {
    try {
      Map<?, ?> result = cloudinary.uploader().destroy(publicId, ObjectUtils.asMap(
          "resource_type", resourceType,
          "type", "upload",
          "invalidate", true));
      Object r = result.get("result");
      if (!"ok".equals(r) && !"not found".equals(r)) {
        throw new IllegalStateException("Cloudinary respondió '" + r + "' al eliminar el archivo");
      }
    } catch (IOException e) {
      throw new IllegalStateException("No se pudo eliminar el archivo en Cloudinary: " + e.getMessage(), e);
    }
  }
}

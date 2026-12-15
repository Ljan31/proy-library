package com.proyecto.fhce.library.config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.storage")
public class StorageProperties {

  private Map<String, TipoStorage> tipos = new HashMap<>();

  /**
   * Almacenamiento remoto opcional. Con enabled=false (por defecto) todo se
   * guarda en disco como siempre.
   */
  private CloudinaryConfig cloudinary = new CloudinaryConfig();

  public Map<String, TipoStorage> getTipos() {
    return tipos;
  }

  public void setTipos(Map<String, TipoStorage> tipos) {
    this.tipos = tipos;
  }

  public CloudinaryConfig getCloudinary() {
    return cloudinary;
  }

  public void setCloudinary(CloudinaryConfig cloudinary) {
    this.cloudinary = cloudinary;
  }

  public static class CloudinaryConfig {
    private boolean enabled = false;
    private String cloudName;
    private String apiKey;
    private String apiSecret;
    private String folder = "sigeb";
    /** Tipos (claves de app.storage.tipos) que van a Cloudinary. Vacío = todos. */
    private List<String> tipos = new ArrayList<>();
    private int maxDownloadMb = 25;

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public String getCloudName() {
      return cloudName;
    }

    public void setCloudName(String cloudName) {
      this.cloudName = cloudName;
    }

    public String getApiKey() {
      return apiKey;
    }

    public void setApiKey(String apiKey) {
      this.apiKey = apiKey;
    }

    public String getApiSecret() {
      return apiSecret;
    }

    public void setApiSecret(String apiSecret) {
      this.apiSecret = apiSecret;
    }

    public String getFolder() {
      return folder;
    }

    public void setFolder(String folder) {
      this.folder = folder;
    }

    public List<String> getTipos() {
      return tipos;
    }

    public void setTipos(List<String> tipos) {
      this.tipos = tipos == null ? new ArrayList<>() : tipos;
    }

    public int getMaxDownloadMb() {
      return maxDownloadMb;
    }

    public void setMaxDownloadMb(int maxDownloadMb) {
      this.maxDownloadMb = maxDownloadMb;
    }

    /** ¿Este tipo (clave en minúsculas, p. ej. "logos") se envía a Cloudinary? */
    public boolean incluye(String clave) {
      if (tipos == null || tipos.stream().allMatch(t -> t == null || t.isBlank())) {
        return true;
      }
      return tipos.stream().anyMatch(t -> t != null && t.trim().toLowerCase(Locale.ROOT).equals(clave));
    }
  }

  public static class TipoStorage {
    private String rutaBase;
    private String urlBase;

    public String getRutaBase() {
      return rutaBase;
    }

    public void setRutaBase(String rutaBase) {
      this.rutaBase = rutaBase;
    }

    public String getUrlBase() {
      return urlBase;
    }

    public void setUrlBase(String urlBase) {
      this.urlBase = urlBase;
    }
  }
}
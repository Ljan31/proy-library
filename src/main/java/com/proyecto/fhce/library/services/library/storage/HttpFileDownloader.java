package com.proyecto.fhce.library.services.library.storage;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;

/**
 * Descarga con java.net.http (sin dependencias). Defensas:
 * - solo hosts permitidos y HTTPS (evita SSRF si una URL de la BD fuese
 * manipulada);
 * - no sigue redirecciones;
 * - tamaño máximo (no carga archivos arbitrariamente grandes en memoria);
 * - timeouts de conexión y de petición.
 */
public class HttpFileDownloader implements FileDownloader {

  /** El archivo ya no existe en el servidor remoto. */
  public static class NotFound extends IOException {
    private static final long serialVersionUID = 1L;

    public NotFound(String message) {
      super(message);
    }
  }

  private final HttpClient client;
  private final Set<String> allowedHosts;
  private final boolean httpsOnly;
  private final long maxBytes;
  private final Duration timeout;

  public HttpFileDownloader(Set<String> allowedHosts, boolean httpsOnly, long maxBytes, Duration timeout) {
    this.allowedHosts = allowedHosts;
    this.httpsOnly = httpsOnly;
    this.maxBytes = maxBytes;
    this.timeout = timeout;
    this.client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(timeout).build();
  }

  public static HttpFileDownloader forCloudinary(int maxMb) {
    return new HttpFileDownloader(Set.of(CloudinaryUrl.HOST), true, Math.max(1, maxMb) * 1024L * 1024L,
        Duration.ofSeconds(30));
  }

  @Override
  public byte[] download(String url) throws IOException {
    URI uri;
    try {
      uri = URI.create(url);
    } catch (IllegalArgumentException e) {
      throw new IOException("URL remota no válida");
    }
    if ((httpsOnly && !"https".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null
        || !allowedHosts.contains(uri.getHost().toLowerCase())) {
      throw new IOException("Host o protocolo no permitido para la descarga");
    }

    HttpResponse<InputStream> res;
    try {
      res = client.send(HttpRequest.newBuilder(uri).timeout(timeout).GET().build(),
          HttpResponse.BodyHandlers.ofInputStream());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Descarga interrumpida");
    }

    try (InputStream in = res.body()) {
      int status = res.statusCode();
      if (status == 404) {
        throw new NotFound("El archivo no existe en el almacenamiento remoto");
      }
      if (status == 401 || status == 403) {
        throw new IOException("El servicio remoto denegó la entrega del archivo (HTTP " + status
            + "). En cuentas Free de Cloudinary los PDF/ZIP están bloqueados hasta activarlos en Security");
      }
      if (status != 200) {
        throw new IOException("Respuesta inesperada del almacenamiento remoto: HTTP " + status);
      }
      long declared = res.headers().firstValueAsLong("Content-Length").orElse(-1);
      if (declared > maxBytes) {
        throw new IOException("El archivo remoto excede el tamaño máximo permitido");
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(8192, Math.min(declared, maxBytes)));
      byte[] buf = new byte[64 * 1024];
      long total = 0;
      int n;
      while ((n = in.read(buf)) > 0) {
        total += n;
        if (total > maxBytes) {
          throw new IOException("El archivo remoto excede el tamaño máximo permitido");
        }
        out.write(buf, 0, n);
      }
      return out.toByteArray();
    }
  }
}

# Almacenamiento opcional en Cloudinary (SIGEB)

Los archivos que sube la aplicación (portadas, logos, PDFs, plantillas, firmas, sellos, respaldos de encargados) pueden
guardarse en **Cloudinary** en lugar del disco del servidor. **Es opcional y viene apagado:** con
`app.storage.cloudinary.enabled=false` todo funciona exactamente como antes (disco local + `WebConfig`).

## 1. Cómo activarlo

**1. Dependencia** — `pom.xml`, dentro de `<dependencies>`:

```xml
<!-- Cloudinary: almacenamiento opcional de archivos (SDK 2.x usa Apache HttpClient 5) -->
<dependency>
    <groupId>com.cloudinary</groupId>
    <artifactId>cloudinary-http5</artifactId>
    <version>2.4.0</version>
</dependency>
```

(2.4.0 era la versión publicada al preparar este cambio; use la última estable de Maven Central.)

**2. Propiedades** — al final de `application.properties`:

```properties
# ==========================================
# CLOUDINARY (almacenamiento opcional de archivos)
# ==========================================
app.storage.cloudinary.enabled=${CLOUDINARY_ENABLED:false}
app.storage.cloudinary.cloud-name=${CLOUDINARY_CLOUD_NAME:}
app.storage.cloudinary.api-key=${CLOUDINARY_API_KEY:}
app.storage.cloudinary.api-secret=${CLOUDINARY_API_SECRET:}
# Carpeta raíz dentro de Cloudinary: se crea sigeb/logos/, sigeb/pdfs/, ... (use otra por entorno: sigeb-dev, sigeb-prod)
app.storage.cloudinary.folder=${CLOUDINARY_FOLDER:sigeb}
# Tipos que van a Cloudinary (claves de app.storage.tipos). Vacío = todos.
# Ej.: CLOUDINARY_TIPOS=logos,portadas,pdfs  -> el resto sigue en disco
app.storage.cloudinary.tipos=${CLOUDINARY_TIPOS:}
# Tamaño máximo (MB) al leer un archivo remoto en memoria (plantillas, firmas, sellos)
app.storage.cloudinary.max-download-mb=25
```

**3. Variables de entorno** (nunca en el repositorio; el _API secret_ es una credencial):

```
CLOUDINARY_ENABLED=true
CLOUDINARY_CLOUD_NAME=<su cloud name>
CLOUDINARY_API_KEY=<api key>
CLOUDINARY_API_SECRET=<api secret>
```

En `docker-compose.yml`, bajo `environment:` del servicio de la app:

```yaml
CLOUDINARY_ENABLED: ${CLOUDINARY_ENABLED:-false}
CLOUDINARY_CLOUD_NAME: ${CLOUDINARY_CLOUD_NAME:-}
CLOUDINARY_API_KEY: ${CLOUDINARY_API_KEY:-}
CLOUDINARY_API_SECRET: ${CLOUDINARY_API_SECRET:-}
```

**4. Cuenta Free: habilite los PDF.** Cloudinary **bloquea por defecto la entrega de PDF y ZIP en cuentas Free**: la subida
funciona pero al abrir la URL falla. Active _Settings → Security → "Allow delivery of PDF and ZIP files"_. Si una URL
bloqueada se pidió antes de activarlo, el CDN puede cachear el error unos minutos.

Si `enabled=true` pero falta alguna credencial, **la aplicación no arranca** y el mensaje indica qué propiedad falta.

## 2. Qué cambia y qué no

|                                       | Cloudinary deshabilitado                                               | Cloudinary habilitado                                                                                 |
| ------------------------------------- | ---------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------- |
| `guardar(tipo, archivo)`              | Disco → URL relativa `/logos/<uuid>.png`                               | Cloudinary → URL absoluta `https://res.cloudinary.com/<cloud>/image/upload/v…/sigeb/logos/<uuid>.png` |
| Archivo guardado antes (URL relativa) | Igual                                                                  | **Sigue funcionando en disco**: leer y eliminar usan la ruta de siempre                               |
| Archivo en Cloudinary                 | Se puede leer (URL pública); no se puede eliminar (se avisa en el log) | Leer y eliminar                                                                                       |
| Firma pública de `StorageService`     | Sin cambios                                                            | Sin cambios: ningún servicio de negocio se modificó                                                   |

- El destino de **cada lectura/borrado se decide por la forma de la URL guardada** (absoluta de Cloudinary vs. relativa),
  por eso se puede activar y desactivar sin migrar datos.
- Imágenes → recurso `image`; PDF y plantillas `.docx` → recurso `raw` (el `public_id` incluye la extensión).
- Nombres generados por el servidor (UUID); la extensión se sanea (nunca llegan caracteres de ruta a Cloudinary).
- Las validaciones de tipo/tamaño de `validarArchivo` se aplican **antes** de subir.
- **No hay respaldo silencioso a disco:** si Cloudinary falla al subir, la operación falla con un error claro (evita
  estados mixtos difíciles de rastrear).
- Si **eliminar** en Cloudinary falla (red), se registra un `warn` y la operación de negocio continúa: el archivo queda
  huérfano, que es preferible a revertir una operación ya realizada.
- `LibroLoteService` llama `eliminar(url, PORTADAS)` y `eliminar(url, PDFS)` con la misma URL; igual que en disco, una URL
  de otro tipo se ignora (hay una prueba que lo garantiza).

### No cambia (sigue en disco)

Los **certificados PDF generados** (`app.certificados.ruta-base`) no pasan por `StorageService` y no se tocaron.

## 3. Impacto en el frontend

Las URLs de archivos que devuelve la API **pueden ser absolutas** (`https://res.cloudinary.com/...`). Si el front hace
`API_BASE + url`, las imágenes de Cloudinary se romperán. Centralizar:

```js
export const resolveFileUrl = (url) =>
  !url ? null : /^https?:\/\//i.test(url) ? url : `${API_BASE}${url}`;
```

Además:

- CSP (si existe): permitir `https://res.cloudinary.com` en `img-src` y, si se incrustan PDFs, en `frame-src`/`object-src`.
- El atributo `download` de `<a>` **se ignora en enlaces a otro dominio**: el navegador abrirá el archivo en vez de descargarlo.

## 4. Archivos existentes

Activar Cloudinary **no migra** lo ya guardado en disco; esos archivos siguen sirviéndose desde el servidor. Migrarlos es
una tarea aparte (subir cada archivo y actualizar la URL en su tabla); puede hacerse después sin riesgo.

## 5. Backups (módulo Backup & Restore)

El módulo respalda las carpetas locales. **Los archivos nuevos que vayan a Cloudinary no entran en esos backups**; la base
de datos (que sí se respalda) conservará sus URLs. Cloudinary es el responsable de su durabilidad: revise las opciones de
copia/retención de su plan. Si quiere conservar localmente los documentos más sensibles, use `CLOUDINARY_TIPOS` para
dejarlos en disco (p. ej. todos menos `respaldos_encargados`).

## 6. Seguridad y privacidad

- Credenciales solo por variables de entorno; el _secret_ no se registra en logs.
- Las lecturas remotas (plantillas, firmas, sellos) solo contactan `https://res.cloudinary.com`, **no siguen redirecciones**,
  tienen timeout y tope de tamaño (protege de SSRF si una URL de la BD fuese manipulada).
- Los archivos se suben como **públicos** (`type=upload`), con nombre UUID no adivinable. Es el mismo nivel de exposición
  que hoy (rutas estáticas `permitAll`), **no una mejora**. `respaldos_encargados` contiene documentos personales y
  `firmas_/sellos_certificado` son material oficial: valoren si deben salir del servidor, o usar entrega autenticada
  (`type=authenticated` + URLs firmadas), que requeriría cambios en el front.
- Subir archivos a un tercero implica tratamiento de datos fuera de su infraestructura: confirmar que es aceptable.

## 7. Cómo volver atrás

`CLOUDINARY_ENABLED=false` y reiniciar: los archivos **nuevos** vuelven a disco; los ya subidos a Cloudinary se siguen
leyendo, pero su eliminación se omite (quedan huérfanos). No hace falta tocar la base de datos.

## 8. Limitaciones conocidas

- Se carga el archivo completo en memoria al subir (`getBytes()`); respeta los límites de multipart de la app y de su plan
  de Cloudinary (verifique los tamaños máximos de su plan; libros PDF grandes pueden excederlos).
- Solo se reconocen URLs de `res.cloudinary.com` (no dominios propios/CNAME).
- No hay migración automática de archivos locales ni reintentos de subida.

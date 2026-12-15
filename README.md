# 📚 SIGEB — Sistema de Gestión Bibliotecaria

**API REST multi-biblioteca para gestionar catálogo, préstamos, reservas, sanciones, certificados de no adeudo y reportes, con políticas configurables por biblioteca y por rol.**

![Java 17](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot 3.5.9](https://img.shields.io/badge/Spring_Boot-3.5.9-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-336791?logo=postgresql&logoColor=white)
![JWT](https://img.shields.io/badge/Auth-JWT-000000?logo=jsonwebtokens&logoColor=white)
![OpenAPI 3](https://img.shields.io/badge/OpenAPI-3-85EA2D?logo=swagger&logoColor=black)
![Docker](https://img.shields.io/badge/Docker-ready-2496ED?logo=docker&logoColor=white)

---

## Tabla de contenidos

- [Características](#-características)
- [Arquitectura](#-arquitectura)
- [Modelo de dominio](#-modelo-de-dominio)
- [Stack tecnológico](#-stack-tecnológico)
- [Inicio rápido](#-inicio-rápido)
- [Configuración](#️-configuración)
- [API y autenticación](#-api-y-autenticación)
- [Reglas de negocio](#-reglas-de-negocio)
- [Archivos y almacenamiento](#-archivos-y-almacenamiento)
- [Backup & Restore](#-backup--restore)
- [Pruebas](#-pruebas)
- [Estructura del proyecto](#-estructura-del-proyecto)
- [Hoja de ruta](#-hoja-de-ruta)

---

## ✨ Características

| Área                           | Qué ofrece                                                                                                                                                                           |
| ------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| **Usuarios y seguridad**       | Autenticación JWT sin estado, roles (`ADMIN`, `BIBLIOTECARIO`, `AUXILIAR`, `ESTUDIANTE`) y permisos granulares por módulo, personas, carreras y asignación usuario-carrera.          |
| **Multi-biblioteca**           | Bibliotecas de tipo _carrera_ o _facultativa_, con encargados (principal / auxiliar), horarios y estado propios.                                                                     |
| **Catálogo**                   | Libros, autores, categorías, ediciones y ejemplares físicos con historial de estados y condición física. Carga de catálogo por lote.                                                 |
| **Préstamos**                  | Préstamos en **sala** o a **domicilio**, renovación, devolución y detección automática de vencidos.                                                                                  |
| **Configuración de préstamos** | Plazos, límite de ejemplares, multa por día, suspensión y días de reserva **parametrizables sin tocar el código**, resueltos por prioridad _rol + biblioteca → biblioteca → global_. |
| **Reservas**                   | Cola de reservas con asignación automática de ejemplares disponibles y vencimiento programado.                                                                                       |
| **Sanciones**                  | Multas y/o suspensiones generadas y actualizadas automáticamente por retraso, daño o pérdida; pago y condonación.                                                                    |
| **Certificados de no adeudo**  | Solicitud → aprobación → emisión desde plantillas **DOCX** (marcadores, firma, sello y **código QR**), conversión a PDF y **validación pública** del certificado.                    |
| **Notificaciones**             | Recordatorios de devolución, vencimientos, reservas disponibles, sanciones y certificados (canal `SISTEMA` activo).                                                                  |
| **Reportes**                   | Dashboard, inventario, estado y deterioro de ejemplares, libros más/menos prestados, préstamos activos y por vencer, devoluciones pendientes, sanciones y certificados.              |
| **Auditoría**                  | Registro de acciones relevantes consultable por API.                                                                                                                                 |
| **Archivos**                   | Portadas, logos, PDFs, plantillas, firmas y sellos en disco local o, de forma opcional, en **Cloudinary**.                                                                           |
| **Backup & Restore**           | Copias verificables de PostgreSQL y archivos, con restauración aislada de prueba.                                                                                                    |
| **Documentación viva**         | API documentada con OpenAPI / Swagger UI.                                                                                                                                            |

---

## 🏗 Arquitectura

Aplicación monolítica modular en capas, con la lógica de negocio concentrada en los servicios y sin exponer entidades JPA (DTOs en toda la frontera HTTP).

```mermaid
flowchart LR
    C[Cliente web / API] -->|HTTPS + JWT| F[Filtro JWT<br/>Spring Security]
    F --> CT[Controllers<br/>REST + validación]
    CT --> S[Services<br/>reglas de negocio]
    S --> R[Repositories<br/>Spring Data JPA]
    R --> DB[(PostgreSQL)]
    S --> ST[StorageService<br/>disco local / Cloudinary]
    SCH[Tareas programadas<br/>@Scheduled] --> S
```

**Principio de diseño:** las reglas de préstamo (plazos, multas, suspensiones, límites) viven **únicamente** en `ConfiguracionPrestamoService`. Préstamos, reservas y sanciones lo consultan en lugar de implementar lógica propia, y cada préstamo guarda el `idConfig` aplicado para que un cambio posterior de reglas no altere el histórico.

---

## 🗂 Modelo de dominio

Vista simplificada de las entidades principales y sus relaciones:

```mermaid
erDiagram
    USUARIO ||--o| PERSONA : "datos personales"
    USUARIO }o--o{ ROLE : "users_roles"
    ROLE }o--o{ PERMISO : "roles_permissions"
    USUARIO ||--o{ USUARIO_CARRERA : "tiene"
    CARRERA ||--o{ USUARIO_CARRERA : "tiene"
    CARRERA ||--o{ BIBLIOTECA : "tiene"
    BIBLIOTECA ||--o{ BIBLIOTECA_ENCARGADO : "tiene"
    USUARIO ||--o{ BIBLIOTECA_ENCARGADO : "tiene"
    BIBLIOTECA ||--o{ CONFIGURACION_PRESTAMO : "reglas"
    CATEGORIA_LIBRO ||--o{ LIBRO : "tiene"
    LIBRO }o--o{ AUTOR : "tiene"
    LIBRO ||--o{ EDICION : "tiene"
    EDICION ||--o{ EJEMPLAR : "tiene"
    BIBLIOTECA ||--o{ EJEMPLAR : "tiene"
    EJEMPLAR ||--o{ HISTORIAL_ESTADO_EJEMPLAR : "tiene"
    EJEMPLAR ||--o{ PRESTAMO : "tiene"
    USUARIO ||--o{ PRESTAMO : "tiene"
    PRESTAMO ||--o{ SANCION : "tiene"
    USUARIO ||--o{ SANCION : "tiene"
    USUARIO ||--o{ RESERVA : "tiene"
    LIBRO ||--o{ RESERVA : "tiene"
    RAZON_CERTIFICADO ||--o{ SOLICITUD_CERTIFICADO : "tiene"
    SOLICITUD_CERTIFICADO ||--o| CERTIFICADO_NO_DEUDA : "genera"
    BIBLIOTECA ||--o{ FORMATO_CERTIFICADO : "plantilla"
    USUARIO ||--o{ AUDITORIA : "tiene"
```

---

## 🧰 Stack tecnológico

| Capa                 | Tecnología                                                        |
| -------------------- | ----------------------------------------------------------------- |
| Lenguaje / Framework | Java 17 · Spring Boot 3.5.9 (Web, Data JPA, Security, Validation) |
| Base de datos        | PostgreSQL 16                                                     |
| Seguridad            | Spring Security · JWT (jjwt 0.11.5)                               |
| Documentación de API | springdoc-openapi 2.8.4 (Swagger UI)                              |
| Documentos           | docx4j (plantillas DOCX → PDF) · ZXing (códigos QR)               |
| Build / Contenedores | Maven (wrapper incluido) · Docker · Docker Compose                |
| Pruebas              | JUnit 5 · Spring Boot Test                                        |

---

## 🚀 Inicio rápido

### Requisitos

- **Java 17** (JDK) y Maven (se incluye `./mvnw`)
- **PostgreSQL 16** (o Docker)
- Docker y Docker Compose (solo para la opción A)

### Opción A — Docker Compose

```bash
# 1. Variables de entorno
cp .env.example .env        # edite los valores: contraseña de BD y JWT_SECRET

# 2. Levantar PostgreSQL + backend (+ frontend si está disponible)
docker compose up -d --build

# 3. Comprobar
curl -i http://localhost:8098/v3/api-docs
```

> El `docker-compose.yml` está pensado para una carpeta raíz que contiene `springboot-library/` (este proyecto) y `library-sigeb/` (cliente web Vue). Si solo clona el backend, cambie `build.context` del servicio `backend` a `.` y elimine el servicio `frontend`.

Los archivos subidos se persisten en `./uploads` (montado en `/app/uploads`).

### Opción B — Ejecución local

```bash
# 1. Crear la base de datos
createdb -U postgres db_proy_library

# 2. Definir los secretos en el entorno (nunca en el repositorio)
export DB_PASSWORD='su-contraseña-de-postgres'
export JWT_SECRET="$(openssl rand -base64 48)"
#   PowerShell:  $env:DB_PASSWORD = '...' ; $env:JWT_SECRET = '...'

# 3. Ejecutar (perfil dev por defecto)
./mvnw spring-boot:run
```

La API queda en **http://localhost:8098** y Hibernate crea/actualiza las tablas al arrancar. En el perfil `dev` los archivos se guardan en `../uploads/`.

> **Datos de demostración:** en entornos de desarrollo, `POST /api/seed` carga roles, permisos y usuarios de ejemplo (el código está en `DataSeedService`). **No lo use en producción.**

---

## ⚙️ Configuración

### Variables de entorno

| Variable                 | Obligatoria | Descripción                                                                                                                |
| ------------------------ | ----------- | -------------------------------------------------------------------------------------------------------------------------- |
| `DB_URL`                 | docker/prod | URL JDBC, p. ej. `jdbc:postgresql://postgres:5432/db_proy_library`. En `dev` por defecto `localhost:5432/db_proy_library`. |
| `DB_USER`                | docker/prod | Usuario de PostgreSQL (en `dev` por defecto `postgres`).                                                                   |
| `DB_PASSWORD`            | **sí**      | Contraseña de PostgreSQL.                                                                                                  |
| `JWT_SECRET`             | **sí**      | Clave de firma de los tokens. Use un valor aleatorio de **≥ 32 caracteres**.                                               |
| `SPRING_PROFILES_ACTIVE` | no          | `dev` (defecto), `docker` o `prod`.                                                                                        |
| `DB_NAME`                | compose     | Nombre de la base que crea el contenedor de PostgreSQL.                                                                    |
| `CLOUDINARY_*`           | no          | Almacenamiento opcional en la nube. Ver [docs/CLOUDINARY.md](docs/CLOUDINARY.md).                                          |
| `BACKUP_*`               | no          | Módulo de backup. Ver [docs/BACKUP_RESTORE.md](docs/BACKUP_RESTORE.md).                                                    |

### Perfiles

| Perfil   | Uso              | Rutas de archivos  |
| -------- | ---------------- | ------------------ |
| `dev`    | Desarrollo local | `../uploads/...`   |
| `docker` | `docker compose` | `/app/uploads/...` |
| `prod`   | Servidor         | `/opt/uploads/...` |

Otras propiedades relevantes: puerto `8098`, expiración del JWT `24 h` (`app.jwt.expiration`), tamaño máximo de subida `100 MB`, zona horaria JSON `America/La_Paz`.

---

## 🔐 API y autenticación

- **Swagger UI:** <http://localhost:8098/swagger-ui/index.html>
- **Especificación OpenAPI:** <http://localhost:8098/v3/api-docs>

### Autenticarse

```bash
curl -s -X POST http://localhost:8098/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"<usuario>","password":"<contraseña>"}'
```

La respuesta usa el envoltorio `ApiResponse` e incluye el `token`, el usuario, sus roles y bibliotecas:

```json
{
  "success": true,
  "message": "...",
  "data": { "token": "eyJ...", "username": "...", "roles": ["ROLE_ADMIN"] }
}
```

Use el token en las siguientes peticiones: `Authorization: Bearer <token>`.

### Módulos de la API

| Módulo                              | Ruta base                                                                                                   |
| ----------------------------------- | ----------------------------------------------------------------------------------------------------------- |
| Autenticación                       | `/api/auth` (`login`, `register`, `logout`, `me`)                                                           |
| Usuarios, personas, roles, permisos | `/api/users` · `/api/personas` · `/api/roles` · `/api/permisos`                                             |
| Carreras y asignaciones             | `/api/carreras` · `/api/usuarios-carreras`                                                                  |
| Bibliotecas y encargados            | `/api/bibliotecas` · `/api/bibliotecas/{id}/encargados`                                                     |
| Catálogo                            | `/api/libros` · `/api/autores` · `/api/categorias` · `/api/ediciones` · `/api/ejemplares` · `/api/catalogo` |
| Préstamos                           | `/api/prestamos`                                                                                            |
| Reservas                            | `/api/reservas`                                                                                             |
| Sanciones                           | `/api/sanciones`                                                                                            |
| Configuración de préstamos          | `/api/configuraciones-prestamo`                                                                             |
| Certificados                        | `/api/certificados` · `/api/solicitudes-certificado` · `/api/razones-certificado` · `/api/plantillas`       |
| Notificaciones                      | `/api/notificaciones`                                                                                       |
| Reportes                            | `/api/reportes`                                                                                             |
| Auditoría                           | `/api/auditoria`                                                                                            |

### Acceso público (sin token)

Catálogo de solo lectura (libros, categorías, bibliotecas, carreras y ejemplares), registro de estudiantes, solicitud de certificado y **validación pública de certificados** (`/api/certificados/validar/**`). El resto de endpoints requiere autenticación y, según el módulo, un rol (`@PreAuthorize`).

---

## 📐 Reglas de negocio

### Configuración de préstamos

La regla aplicable se resuelve con `GET /api/configuraciones-prestamo/resolver?bibliotecaId=&rolId=&tipoPrestamo=` siguiendo este orden estricto:

| Prioridad | Combinación      |
| --------- | ---------------- |
| 1.º       | Rol + Biblioteca |
| 2.º       | Solo biblioteca  |
| 3.º       | Global           |

Cada configuración define días máximos de préstamo, ejemplares permitidos (sala / domicilio), multa por día, tope de días de multa, días de suspensión y días para recoger una reserva. La multa se calcula como `min(díasRetraso, multaMaxDias) × multaPorDia`.

### Ciclo de vida

- **Préstamo:** `ACTIVO` → `DEVUELTO` · `VENCIDO` · `RENOVADO`
- **Reserva:** `ACTIVA` → `NOTIFICADA` → `ATENDIDA` (o `CANCELADA` / `VENCIDA`)
- **Sanción:** tipos `MULTA`, `SUSPENSION`, `MULTA_Y_SUSPENSION`; estados `ACTIVA`, `PAGADA`, `CONDONADA`
- **Certificado:** `VIGENTE`, `VENCIDO`, `ANULADO`

### Tareas programadas (zona horaria del servidor)

| Hora  | Tarea                                                                                |
| ----- | ------------------------------------------------------------------------------------ |
| 00:30 | Expirar reservas notificadas que no se recogieron a tiempo                           |
| 01:00 | Marcar préstamos vencidos                                                            |
| 02:00 | Asignar ejemplares disponibles a reservas en cola · Actualizar certificados vencidos |
| 02:30 | Generar sanciones por préstamos vencidos y actualizar multas                         |
| 03:00 | Cerrar suspensiones cumplidas                                                        |
| 09:00 | Notificar préstamos por vencer                                                       |

### Certificados de no adeudo

1. El usuario envía una **solicitud** indicando la razón y la biblioteca.
2. Un bibliotecario/administrador la **aprueba o rechaza**.
3. Al emitirse, se completa la **plantilla DOCX** de la biblioteca (datos, firma, sello y QR) y se convierte a PDF.
4. Cualquier persona puede **verificar su autenticidad** con el código/QR en `/api/certificados/validar/...`.

### Notificaciones

Tipos: recordatorio de devolución, vencimiento, reserva disponible, sanción y certificado. El canal **`SISTEMA`** está activo; el canal `EMAIL` está preparado en el código pero deshabilitado (requiere `spring-boot-starter-mail`), y `SMS` está reservado.

---

## 🗄 Archivos y almacenamiento

Los archivos (portadas, logos, PDFs, respaldos de encargados, plantillas, firmas y sellos) se gestionan mediante `StorageService`:

- **Por defecto:** disco local, servidos como recursos estáticos bajo `/portadas`, `/logos`, `/pdfs`, etc. En Docker, monte un volumen persistente en `/app/uploads`.
- **Opcional — Cloudinary:** actívelo con `CLOUDINARY_ENABLED=true` sin cambiar el código de negocio; los archivos antiguos en disco siguen funcionando. Guía completa: **[docs/CLOUDINARY.md](docs/CLOUDINARY.md)**.

---

## 💾 Backup & Restore

Módulo de copias de seguridad para **PostgreSQL + archivos persistentes** (solo `ROLE_ADMIN`):

- Backups manuales y programados (desactivado por defecto), con manifiesto, hashes SHA-256 y verificación de integridad.
- Restauración **aislada** en una base de prueba (nunca sobre la base en uso).
- Retención configurable, descarga de artefactos y trabajos asíncronos con estado persistente.

Documentación operativa y de recuperación ante desastres: **[docs/BACKUP_RESTORE.md](docs/BACKUP_RESTORE.md)** · Ejemplos de peticiones: [`docs/backup-requests.http`](docs/backup-requests.http).

---

## 🧪 Pruebas

```bash
./mvnw test
```

Pruebas de integración opcionales que requieren servicios externos (se omiten si no hay credenciales):

```bash
# Backup/restore contra PostgreSQL real (use una base desechable)
BACKUP_IT_JDBC_URL=jdbc:postgresql://localhost:5432/test_db BACKUP_IT_USER=postgres BACKUP_IT_PASSWORD=... \
  ./mvnw test -Dtest=PostgresBackupIT

# Cloudinary real
CLOUDINARY_CLOUD_NAME=... CLOUDINARY_API_KEY=... CLOUDINARY_API_SECRET=... \
  ./mvnw test -Dtest=CloudinaryFileStoreIT
```

---

## 📁 Estructura del proyecto

```
springboot-library/
├── src/main/java/com/proyecto/fhce/library/
│   ├── controllers/      # Endpoints REST (sin lógica de negocio)
│   ├── services/         # Reglas de negocio (library, loads, notificaciones, reporte, users, storage)
│   ├── repositories/     # Spring Data JPA
│   ├── entities/         # Modelo JPA
│   ├── dto/              # request / response (no se exponen entidades)
│   ├── mapper/           # Entidad ⇄ DTO
│   ├── security/         # JWT, filtros, configuración de Spring Security
│   ├── config/           # Propiedades y configuración (storage, web)
│   ├── enums/            # Estados y tipos del dominio
│   ├── exception/        # Excepciones de negocio y manejo global
│   └── backup/           # Módulo Backup & Restore
├── src/main/resources/   # application*.properties por perfil
├── docs/                 # Documentación operativa
├── Dockerfile
├── docker-compose.yml
└── pom.xml
```

---

## 🗺 Hoja de ruta

- [ ] Migraciones de esquema versionadas (Flyway/Liquibase) en lugar de `ddl-auto=update`.
- [ ] Habilitar el canal de notificaciones por **EMAIL**.
- [ ] Ampliar la cobertura de pruebas automatizadas (servicios de préstamos, sanciones y seguridad).
- [ ] Pipeline de CI (compilación, pruebas y análisis estático).
- [ ] Migración opcional de archivos existentes a Cloudinary.

---

<p align="center">Desarrollado para la gestión de bibliotecas académicas · <b>SIGEB</b></p>

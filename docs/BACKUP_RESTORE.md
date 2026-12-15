# Módulo Backup & Restore (SIGEB)

Respalda **la base PostgreSQL** y **los archivos persistentes** (portadas, logos, PDFs, plantillas, firmas, sellos,
respaldos de encargados, certificados generados) como una unidad lógica verificable. Solo `ROLE_ADMIN`.

## 1. Instalación

| Requisito | Detalle |
|---|---|
| Cliente PostgreSQL | `pg_dump`, `pg_restore`, `psql` **de versión ≥ servidor** (servidor 16 ⇒ `postgresql-client-16`). El `Dockerfile` ya lo instala. En local: `sudo apt install postgresql-client-16`. |
| Directorio de backups | Fuera de `uploads/`. En Docker: volumen `./backups:/app/backups` (ya en `docker-compose.yml`). En servidor: `sudo install -d -m 700 -o <usuario-app> /var/lib/app-backups`. |
| Permiso en PostgreSQL | El usuario de la app necesita `CREATEDB` para el restore aislado: `ALTER ROLE <usuario> CREATEDB;` |
| Tablas | `backups` y `backup_operations` las crea Hibernate (`ddl-auto=update`, como el resto del proyecto). |

## 2. Configuración (`application.properties`)

| Propiedad | Variable de entorno | Defecto |
|---|---|---|
| `app.backup.enabled` | `BACKUP_ENABLED` | `true` |
| `app.backup.storage.local.directory` | `BACKUP_LOCAL_DIR` | `./backups` (dev) — **definir en prod** |
| `app.backup.files.directories` | `BACKUP_SOURCE_DIRS` | vacío (extras `etiqueta=ruta,etiqueta2=ruta2`) |
| `app.backup.scheduler.enabled` | `BACKUP_SCHEDULER_ENABLED` | **`false`** |
| `app.backup.scheduler.cron` / `.zone` | `BACKUP_CRON` / `BACKUP_TIME_ZONE` | `0 0 4 * * *` / `America/La_Paz` |
| `app.backup.retention.max-backups` / `min-verified-backups` / `max-age-days` | — | 30 / 2 / 90 |
| `app.backup.execution.timeout` / `max-concurrent-jobs` | — | `3600s` / `1` |
| `app.backup.postgres.bin-dir` | `PG_BIN_DIR` | vacío (usa el PATH) |

Las carpetas respaldadas **no se fijan a mano**: salen de `app.storage.tipos.*` y `app.certificados.ruta-base`
(difieren entre perfiles `dev`/`docker`/`prod`). El arranque **falla** si el directorio de backups se solapa con alguna.

Credenciales de PostgreSQL: se toman de `spring.datasource.*` y se pasan a `pg_dump` **solo por variable de entorno del
proceso hijo** (`PGPASSWORD`); nunca en argumentos, logs, manifiesto ni respuestas HTTP.

## 3. Qué contiene un backup

```
backups/backup-20261023-040000-a81f/
├── database.dump       pg_dump --format=custom (verificable con pg_restore --list)
├── files.zip           archivos persistentes (etiqueta/ruta/relativa), sin enlaces simbólicos
├── manifest.json       id, fechas, tamaños, SHA-256 de artefactos y de CADA archivo, versiones, consistencia
└── checksums.sha256    compatible con `sha256sum -c`
```
Se genera en `.tmp-<id>/` y solo se publica (rename atómico) si **todo** se verificó. `PARTIAL`/`FAILED` nunca se publican.

## 4. Flujo de uso (ver `docs/backup-requests.http`)

1. `POST /api/backups` → `202` + `operationId`. 2. `GET /api/backups/operations/{operationId}` hasta `COMPLETED`.
3. `POST /api/backups/{id}/verify`. 4. `POST /api/backups/{id}/restore` con `{"confirmation":"<code del backup>"}`.

Estados: `QUEUED → IN_PROGRESS → COMPLETED | FAILED | PARTIAL`, `QUEUED → CANCELLED`. Una operación no puede pasar a
`COMPLETED` sin ejecutarse (transiciones validadas en `BackupStatus`).

## 5. Restauración (siempre AISLADA)

El restore **nunca** toca la base ni las carpetas en uso. Crea `<base>_restore_<id>` y `backups/restores/<base>_restore_<id>/`.
El cliente no puede indicar nombres de base, rutas ni comandos; el servidor decide el destino.

Pasos internos: verificar hashes y manifiesto → extraer archivos a temporal validando rutas (zip-slip) y SHA-256 →
`CREATE DATABASE` → `pg_restore --single-transaction --exit-on-error --no-owner --no-privileges` → comparar nº de tablas con
el manifiesto → publicar archivos.

**No es atómico entre BD y archivos. Compensación:** si falla la BD → se elimina la BD parcial y el temporal; si falla la
publicación de archivos tras restaurar la BD → se elimina la BD restaurada. Producción no se modifica en ningún caso.

### Recuperación ante desastre (reemplazar la base real) — procedimiento MANUAL
Intencionalmente no es un endpoint: el proceso no puede borrar la base a la que está conectado.
1. Detener la aplicación. 2. Verificar: `cd backups/<code> && sha256sum -c checksums.sha256`.
3. `createdb nueva_db && pg_restore --no-owner --no-privileges --exit-on-error -d nueva_db backups/<code>/database.dump`.
4. Extraer `files.zip` en un directorio temporal y copiar cada carpeta (`portadas/`, `pdfs/`, …) a su `ruta-base`.
5. Apuntar `DB_URL` a `nueva_db` (o renombrar bases) y arrancar. 6. Probar login y descarga de un archivo.

## 6. Seguridad
- Todos los endpoints: `@PreAuthorize("hasRole('ADMIN')")` + JWT existente. Códigos de backup: regex estricta generada por el servidor.
- `ProcessBuilder` con argumentos separados (sin shell); nombres de BD validados por regex; la BD real no es destino válido.
- ZIP: sin symlinks, rechazo de rutas absolutas/`..`/`:`/`\`, límite por tamaño declarado (anti zip-bomb), `CREATE_NEW` (no sobrescribe).
- Auditoría: `audit_logs` (acciones HTTP: solicitar, descargar, eliminar, restore) + log `backup.audit` + tabla `backup_operations` (resultado de cada trabajo asíncrono).
- **Descargar `database.dump` entrega TODOS los datos (incluidos hashes de contraseñas)**: acceso solo ADMIN y auditado.

## 7. Consistencia BD ↔ archivos (límites)
Primero se hace el dump (instantánea transaccional) y después se archivan los archivos, de modo que el ZIP contiene todo lo
que el dump pudo referenciar (los nombres son UUID inmutables). Se detectan y marcan `PARTIAL`: archivos modificados durante
la captura o ilegibles. **No detectable**: un archivo borrado entre el dump y la captura. El manifiesto registra
`databaseCapturedAt`, inicio/fin de captura de archivos y cuántos archivos son posteriores al dump. El SHA-256 detecta
corrupción, **no autenticidad**: quien pueda escribir en el directorio de backups puede recalcular todo (proteja el directorio; HMAC firmado es una mejora futura).
Alcance PostgreSQL: **solo la base de la aplicación**, sin roles globales del clúster (`--no-owner`).

## 8. Retención
Nunca elimina: la copia COMPLETED más reciente, las `min-verified-backups` más recientes verificadas, ni una copia con operación en curso. Se aplica tras cada backup exitoso; también protege el `DELETE` manual.

## 9. Añadir almacenamiento S3 (futuro)
Implementar `BackupStorageService` (`createStaging/commit/resolve/open/delete…`; `resolve()` descarga a temporal),
poner `app.backup.storage.local.enabled=false`. `BackupService`, motor y controlador no cambian.

## 10. Pruebas
`mvn test -Dtest=BackupCoreTest` (sin BD). Integración real (BD desechable, cliente PG16, rol con CREATEDB):
`BACKUP_IT_JDBC_URL=jdbc:postgresql://localhost:5432/test_db BACKUP_IT_USER=postgres BACKUP_IT_PASSWORD=... mvn test -Dtest=PostgresBackupIT`

## 11. Limitaciones conocidas
Una sola instancia de la aplicación (la admisión usa bloqueo en memoria + estado en BD; con varias instancias haría falta `pg_advisory_lock`).
Reintentos = solicitar un nuevo backup. Un crash durante un restore puede dejar una BD `*_restore_*` huérfana (elimínela con `DROP DATABASE`).
No se verifican relaciones fila↔archivo específicas del dominio (solo hashes, conteo de tablas y estructura).

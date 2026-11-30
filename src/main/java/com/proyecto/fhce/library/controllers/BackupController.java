package com.proyecto.fhce.library.controllers;

import org.springframework.core.io.InputStreamResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.proyecto.fhce.library.dto.backup.BackupConfigResponse;
import com.proyecto.fhce.library.dto.backup.BackupHealthResponse;
import com.proyecto.fhce.library.dto.backup.BackupResponse;
import com.proyecto.fhce.library.dto.backup.OperationResponse;
import com.proyecto.fhce.library.dto.backup.RestoreRequest;
import com.proyecto.fhce.library.entities.BackupStatus;
import com.proyecto.fhce.library.services.backup.BackupService;
import com.proyecto.fhce.library.storage.BackupStorageService;
import com.proyecto.fhce.library.dto.response.ApiResponse;
import com.proyecto.fhce.library.dto.response.PageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Sin lógica de negocio: valida entrada, delega en BackupService y devuelve
 * DTOs. Solo ROLE_ADMIN.
 */
@RestController
@RequestMapping("/api/backups")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Backup & Restore", description = "Copias de seguridad de PostgreSQL y archivos persistentes")
public class BackupController {

  private final BackupService service;

  public BackupController(BackupService service) {
    this.service = service;
  }

  @PostMapping
  @Operation(summary = "Solicitar un backup completo (asíncrono)")
  public ResponseEntity<ApiResponse<OperationResponse>> create() {
    return ResponseEntity.status(HttpStatus.ACCEPTED)
        .body(ApiResponse.success("Backup encolado", service.requestBackup("MANUAL")));
  }

  @GetMapping
  @Operation(summary = "Listar backups (paginado, filtro por estado)")
  public ResponseEntity<ApiResponse<PageResponse<BackupResponse>>> list(
      @RequestParam(required = false) BackupStatus status,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
        Sort.by(Sort.Direction.DESC, "createdAt"));
    return ResponseEntity.ok(ApiResponse.success(new PageResponse<>(service.list(status, pageable))));
  }

  @GetMapping("/{id}")
  public ResponseEntity<ApiResponse<BackupResponse>> get(@PathVariable Long id) {
    return ResponseEntity.ok(ApiResponse.success(service.get(id)));
  }

  @PostMapping("/{id}/verify")
  @Operation(summary = "Verificar la integridad de un backup (asíncrono)")
  public ResponseEntity<ApiResponse<OperationResponse>> verify(@PathVariable Long id) {
    return ResponseEntity.status(HttpStatus.ACCEPTED)
        .body(ApiResponse.success("Verificación encolada", service.requestVerify(id)));
  }

  @GetMapping("/{id}/download")
  @Operation(summary = "Descargar un artefacto: DATABASE, FILES, MANIFEST o CHECKSUMS")
  public ResponseEntity<InputStreamResource> download(@PathVariable Long id,
      @RequestParam BackupStorageService.Artifact artifact) {
    BackupService.Download d = service.download(id, artifact);
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .contentLength(d.size())
        .header(HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(d.fileName()).build().toString())
        .body(new InputStreamResource(d.stream()));
  }

  @DeleteMapping("/{id}")
  @Operation(summary = "Eliminar un backup respetando la política de retención")
  public ResponseEntity<ApiResponse<OperationResponse>> delete(@PathVariable Long id) {
    return ResponseEntity.ok(ApiResponse.success("Backup eliminado", service.delete(id)));
  }

  @PostMapping("/{id}/restore")
  @Operation(summary = "Restaurar en una base de datos AISLADA (nunca sobre la base en uso)")
  public ResponseEntity<ApiResponse<OperationResponse>> restore(@PathVariable Long id,
      @Valid @RequestBody RestoreRequest request) {
    return ResponseEntity.status(HttpStatus.ACCEPTED)
        .body(ApiResponse.success("Restauración encolada", service.requestRestore(id, request.confirmation())));
  }

  @GetMapping("/operations/{operationId}")
  public ResponseEntity<ApiResponse<OperationResponse>> operation(@PathVariable String operationId) {
    return ResponseEntity.ok(ApiResponse.success(service.getOperation(operationId)));
  }

  @PostMapping("/operations/{operationId}/cancel")
  public ResponseEntity<ApiResponse<OperationResponse>> cancel(@PathVariable String operationId) {
    return ResponseEntity.ok(ApiResponse.success(service.cancel(operationId)));
  }

  @GetMapping("/config")
  public ResponseEntity<ApiResponse<BackupConfigResponse>> config() {
    return ResponseEntity.ok(ApiResponse.success(service.config()));
  }

  @GetMapping("/health")
  public ResponseEntity<ApiResponse<BackupHealthResponse>> health() {
    return ResponseEntity.ok(ApiResponse.success(service.health()));
  }
}

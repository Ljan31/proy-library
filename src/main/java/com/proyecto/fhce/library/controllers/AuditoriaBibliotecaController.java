package com.proyecto.fhce.library.controllers;

import java.time.LocalDateTime;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.proyecto.fhce.library.dto.response.ApiResponse;
import com.proyecto.fhce.library.dto.response.AuditoriaBibliotecaResponse;
import com.proyecto.fhce.library.services.AuditoriaBibliotecaService;

@RestController
@RequestMapping("/api/biblioteca/auditoria")
@PreAuthorize("hasRole('BIBLIOTECARIO')")
public class AuditoriaBibliotecaController {
  private final AuditoriaBibliotecaService auditoriaBibliotecaService;

  public AuditoriaBibliotecaController(AuditoriaBibliotecaService auditoriaBibliotecaService) {
    this.auditoriaBibliotecaService = auditoriaBibliotecaService;
  }

  @GetMapping
  public ResponseEntity<ApiResponse<Page<AuditoriaBibliotecaResponse>>> consultar(
      Authentication auth,
      @RequestParam(required = false) String accion,
      @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE_TIME) LocalDateTime desde,
      @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE_TIME) LocalDateTime hasta,
      Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(
        auditoriaBibliotecaService.consultar(auth.getName(), accion, desde, hasta, pageable)));
  }
}
package com.proyecto.fhce.library.services;

import java.time.LocalDateTime;
import java.util.Set;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.proyecto.fhce.library.constant.AuditoriaTablas;
import com.proyecto.fhce.library.dto.response.AuditoriaBibliotecaResponse;
import com.proyecto.fhce.library.entities.Auditoria;
import com.proyecto.fhce.library.repositories.AuditoriaRepository;
import com.proyecto.fhce.library.repositories.BibliotecaEncargadoRepository;

@Service
public class AuditoriaBibliotecaService {

  // private static final Set<String> TABLAS_VISIBLES = Set.of("Prestamos",
  // "reservas", "sancion", "Ejemplares");
  private static final Set<String> TABLAS_VISIBLES = Set.of(
      AuditoriaTablas.PRESTAMOS, AuditoriaTablas.EJEMPLARES, AuditoriaTablas.EDICIONES, AuditoriaTablas.LIBROS,
      AuditoriaTablas.SOLICITUDES_CERTIFICADO, AuditoriaTablas.CERTIFICADOS);

  private static final int MAX_SIZE = 100;

  private final BibliotecaEncargadoRepository encargadoRepository;
  private final AuditoriaRepository auditoriaRepository;

  public AuditoriaBibliotecaService(BibliotecaEncargadoRepository encargadoRepository,
      AuditoriaRepository auditoriaRepository) {
    this.encargadoRepository = encargadoRepository;
    this.auditoriaRepository = auditoriaRepository;
  }

  @Transactional(readOnly = true)
  public Page<AuditoriaBibliotecaResponse> consultar(
      String username, String accion, LocalDateTime desde, LocalDateTime hasta, Pageable pageable) {

    Long bibliotecaId = encargadoRepository.findByUsuario_UsernameAndActivoTrue(username)
        .map(e -> e.getBiblioteca().getIdBiblioteca())
        .orElseThrow(() -> new AccessDeniedException("No tienes una biblioteca asignada"));

    LocalDateTime fin = hasta != null ? hasta : LocalDateTime.now();
    LocalDateTime ini = desde != null ? desde : fin.minusDays(30);
    if (ini.isAfter(fin))
      throw new IllegalArgumentException("Rango de fechas inválido");

    Pageable p = PageRequest.of(pageable.getPageNumber(),
        Math.min(pageable.getPageSize(), MAX_SIZE),
        Sort.by(Sort.Direction.DESC, "fechaHora"));

    return auditoriaRepository
        .buscarPorBiblioteca(bibliotecaId, TABLAS_VISIBLES, ini, fin, accion, p)
        .map(this::toResponse);
  }

  private AuditoriaBibliotecaResponse toResponse(Auditoria auditoria) {
    String actor = switch (auditoria.getActorTipo()) {
      case USUARIO -> auditoria.getUsuario() != null
          ? auditoria.getUsuario().getUsername()
          : "Usuario eliminado";

      case ANONIMO -> "Solicitante externo" +
          (auditoria.getActorReferencia() != null
              ? " (" + auditoria.getActorReferencia() + ")"
              : "");

      case SISTEMA -> "Sistema";
    };

    return new AuditoriaBibliotecaResponse(
        auditoria.getId_auditoria(),
        auditoria.getAccion(),
        auditoria.getTablaAfectada(),
        auditoria.getId_registro(),
        actor,
        auditoria.getFechaHora(),
        auditoria.getValoresAnteriores(),
        auditoria.getValoresNuevos());
  }
}
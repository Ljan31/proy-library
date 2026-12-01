package com.proyecto.fhce.library.services;

import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.fhce.library.dto.AuditoriaFiltro;
import com.proyecto.fhce.library.dto.response.AuditoriaResponse;
import com.proyecto.fhce.library.dto.response.PageResponse;
import com.proyecto.fhce.library.dto.response.PageResponseA;
import com.proyecto.fhce.library.dto.response.users.UsuarioSimpleResponse;
import com.proyecto.fhce.library.entities.Auditoria;
import com.proyecto.fhce.library.entities.Usuario;
import com.proyecto.fhce.library.enums.ActorTipo;
import com.proyecto.fhce.library.repositories.AuditoriaRepository;
import com.proyecto.fhce.library.repositories.BibliotecaRepository;
import com.proyecto.fhce.library.repositories.UserRepository;

import jakarta.servlet.http.HttpServletRequest;

@Service
@Transactional
public class AuditoriaService {

  private final AuditoriaRepository auditoriaRepository;
  private final UserRepository usuarioRepository;
  private final BibliotecaRepository bibliotecaRepository;
  private final HttpServletRequest request;
  private final ObjectMapper mapper;
  private static final Logger log = LoggerFactory.getLogger(AuditoriaService.class);
  private static final int MAX_SIZE = 100;

  public AuditoriaService(AuditoriaRepository auditoriaRepository, UserRepository usuarioRepository,
      HttpServletRequest request, ObjectMapper mapper, BibliotecaRepository bibliotecaRepository) {
    this.auditoriaRepository = auditoriaRepository;
    this.usuarioRepository = usuarioRepository;
    this.bibliotecaRepository = bibliotecaRepository;
    this.request = request;
    this.mapper = mapper;
  }

  // public void registrar(String accion, String tabla, Long idRegistro,
  // Object anteriores, Object nuevos) {
  // registrar(accion, tabla, idRegistro, anteriores, nuevos, null);
  // }

  // public void registrar(String accion, String tabla, Long idRegistro,
  // Object anteriores, Object nuevos, Long bibliotecaId) {
  // try {
  // Auditoria a = new Auditoria();
  // a.setAccion(accion);
  // a.setTablaAfectada(tabla);
  // a.setId_registro(idRegistro);
  // // Convertir objetos a JSON
  // // ObjectMapper mapper = new ObjectMapper();
  // if (anteriores != null) {
  // a.setValoresAnteriores(mapper.writeValueAsString(anteriores));
  // }
  // if (nuevos != null) {
  // a.setValoresNuevos(mapper.writeValueAsString(nuevos));
  // }
  // Authentication auth = SecurityContextHolder.getContext().getAuthentication();
  // if (auth != null && auth.getPrincipal() instanceof UserDetails) {
  // UserDetails userDetails = (UserDetails) auth.getPrincipal();
  // Usuario usuario =
  // usuarioRepository.findByUsername(userDetails.getUsername()).orElse(null);
  // a.setUsuario(usuario);
  // }
  // a.setIpAddress(getClientIP());
  // if (bibliotecaId != null) {
  // a.setBiblioteca(bibliotecaRepository.getReferenceById(bibliotecaId));
  // }
  // // usuario actual (igual que ahora; null si es proceso del sistema)
  // auditoriaRepository.save(a);
  // } catch (Exception e) {
  // log.error("Error registrando auditoría {} {}#{}", accion, tabla, idRegistro,
  // e);
  // }
  // }

  public void registrar(String accion, String tabla, Long idRegistro,
      Object anteriores, Object nuevos, Long bibliotecaId) {
    registrar(accion, tabla, idRegistro, anteriores, nuevos, bibliotecaId, null);
  }

  public void registrar(String accion, String tabla, Long idRegistro,
      Object anteriores, Object nuevos, Long bibliotecaId, String actorReferencia) {
    try {
      Auditoria a = new Auditoria();
      // ... accion, tabla, idRegistro, JSON, biblioteca (igual que antes)
      a.setAccion(accion);
      a.setTablaAfectada(tabla);
      a.setId_registro(idRegistro);
      // Convertir objetos a JSON
      // ObjectMapper mapper = new ObjectMapper();
      if (anteriores != null) {
        a.setValoresAnteriores(mapper.writeValueAsString(anteriores));
      }
      if (nuevos != null) {
        a.setValoresNuevos(mapper.writeValueAsString(nuevos));
      }
      if (bibliotecaId != null) {
        a.setBiblioteca(bibliotecaRepository.getReferenceById(bibliotecaId));
      }
      Authentication auth = SecurityContextHolder.getContext().getAuthentication();
      boolean autenticado = auth != null && auth.isAuthenticated()
          && auth.getPrincipal() instanceof UserDetails;

      if (autenticado) {
        a.setActorTipo(ActorTipo.USUARIO);
        a.setUsuario(usuarioRepository.findByUsername(auth.getName()).orElse(null));
      } else if (hayRequestHttp()) {
        a.setActorTipo(ActorTipo.ANONIMO);
        a.setActorReferencia(actorReferencia);
      } else {
        a.setActorTipo(ActorTipo.SISTEMA);
      }

      a.setIpAddress(getClientIP());
      auditoriaRepository.save(a);
    } catch (Exception e) {
      log.error("Error registrando auditoría {} {}#{}", accion, tabla, idRegistro, e);
    }
  }

  private boolean hayRequestHttp() {
    return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes;
  }

  @Transactional(readOnly = true)
  public PageResponseA<AuditoriaResponse> buscar(AuditoriaFiltro f, Pageable pageable) {
    if (f.desde() != null && f.hasta() != null && f.desde().isAfter(f.hasta())) {
      throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la final");
    }
    Pageable p = PageRequest.of(
        Math.max(pageable.getPageNumber(), 0),
        Math.min(Math.max(pageable.getPageSize(), 1), MAX_SIZE),
        Sort.by(Sort.Direction.DESC, "fechaHora")); // orden fijo: ignora el sort del cliente

    return PageResponseA.from(
        auditoriaRepository.findAll(AuditoriaSpecs.de(f), p).map(this::convertirResponse));
  }

  public List<AuditoriaResponse> findAll() {
    return auditoriaRepository.findAll()
        .stream()
        .sorted((a, b) -> b.getFechaHora().compareTo(a.getFechaHora()))
        .map(this::convertirResponse)
        .toList();
  }

  public List<AuditoriaResponse> findByUsuario(Long usuarioId) {
    return auditoriaRepository
        .findByUsuarioOrderByFechaDesc(
            usuarioId,
            org.springframework.data.domain.Pageable.unpaged())
        .getContent()
        .stream()
        .map(this::convertirResponse)
        .toList();
  }

  public List<AuditoriaResponse> findByTabla(String tabla) {
    return auditoriaRepository.findByTablaAfectada(tabla)
        .stream()
        .map(this::convertirResponse)
        .toList();
  }

  public List<AuditoriaResponse> findByRegistro(
      String tabla, Long idRegistro) {
    return auditoriaRepository.findByTablaAndRegistro(tabla, idRegistro)
        .stream()
        .map(this::convertirResponse)
        .toList();
  }

  public List<AuditoriaResponse> findByAccion(String accion) {
    return auditoriaRepository.findByAccion(accion)
        .stream()
        .map(this::convertirResponse)
        .toList();
  }

  public List<AuditoriaResponse> findByFechas(
      LocalDateTime inicio, LocalDateTime fin) {
    return auditoriaRepository.findByFechaHoraBetween(inicio, fin)
        .stream()
        .map(this::convertirResponse)
        .toList();
  }

  private AuditoriaResponse convertirResponse(Auditoria auditoria) {

    AuditoriaResponse response = new AuditoriaResponse();

    response.setId_auditoria(auditoria.getId_auditoria());
    response.setAccion(auditoria.getAccion());
    response.setTablaAfectada(auditoria.getTablaAfectada());
    response.setId_registro(auditoria.getId_registro());
    response.setValoresAnteriores(auditoria.getValoresAnteriores());
    response.setValoresNuevos(auditoria.getValoresNuevos());
    response.setFechaHora(auditoria.getFechaHora());
    response.setIpAddress(auditoria.getIpAddress());

    if (auditoria.getUsuario() != null) {
      Usuario usuario = auditoria.getUsuario();

      UsuarioSimpleResponse usuarioResponse = new UsuarioSimpleResponse();
      usuarioResponse.setId_usuario(usuario.getId_usuario());
      usuarioResponse.setUsername(usuario.getUsername());
      usuarioResponse.setNombreCompleto(
          usuario.getPersona().getNombreCompleto());
      usuarioResponse.setEmail(usuario.getPersona().getEmail());
      usuarioResponse.setCi(usuario.getPersona().getCi());

      response.setUsuario(usuarioResponse);
    }
    return response;
  }

  private String getClientIP() {
    var attrs = RequestContextHolder.getRequestAttributes();
    if (!(attrs instanceof ServletRequestAttributes sra))
      return "SISTEMA";
    HttpServletRequest req = sra.getRequest();
    String xf = req.getHeader("X-Forwarded-For");
    return xf == null ? req.getRemoteAddr() : xf.split(",")[0].trim();
  }
}

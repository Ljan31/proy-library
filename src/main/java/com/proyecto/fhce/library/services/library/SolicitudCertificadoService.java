package com.proyecto.fhce.library.services.library;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.proyecto.fhce.library.constant.AuditoriaAcciones;
import com.proyecto.fhce.library.constant.AuditoriaTablas;
import com.proyecto.fhce.library.dto.request.CrearNotificacionRequest;
import com.proyecto.fhce.library.dto.request.library.SolicitudCertificadoRequest;
import com.proyecto.fhce.library.dto.response.library.SolicitudCertificadoResponse;
import com.proyecto.fhce.library.entities.Biblioteca;
import com.proyecto.fhce.library.entities.BibliotecaEncargado;
import com.proyecto.fhce.library.entities.RazonCertificado;
import com.proyecto.fhce.library.entities.SolicitudCertificado;
import com.proyecto.fhce.library.entities.Usuario;
import com.proyecto.fhce.library.enums.EstadoSolicitud;
import com.proyecto.fhce.library.enums.RolEncargado;
import com.proyecto.fhce.library.enums.notificaciones.CanalNotificacion;
import com.proyecto.fhce.library.enums.notificaciones.TipoNotificacion;
import com.proyecto.fhce.library.exception.BusinessException;
import com.proyecto.fhce.library.exception.ResourceNotFoundException;
import com.proyecto.fhce.library.repositories.BibliotecaRepository;
import com.proyecto.fhce.library.repositories.RazonCertificadoRepository;
import com.proyecto.fhce.library.repositories.SolicitudCertificadoRepository;
import com.proyecto.fhce.library.repositories.UserRepository;
import com.proyecto.fhce.library.services.AuditoriaService;
import com.proyecto.fhce.library.services.loads.CertificadoNoDeudaServiceImpl;
import com.proyecto.fhce.library.services.notificaciones.NotificacionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class SolicitudCertificadoService {

  private final SolicitudCertificadoRepository solicitudRepository;
  private final BibliotecaRepository bibliotecaRepository;
  private final UserRepository usuarioRepository;
  private final RazonCertificadoRepository razonCertificadoRepository;
  private final NotificacionService notificacionService;
  private final AuditoriaService auditoriaService;
  private static final Logger log = LoggerFactory.getLogger(CertificadoNoDeudaServiceImpl.class);
  private static final Set<CanalNotificacion> CANALES_AVISO = EnumSet.of(CanalNotificacion.SISTEMA,
      CanalNotificacion.EMAIL);

  public SolicitudCertificadoService(
      SolicitudCertificadoRepository solicitudRepository,
      BibliotecaRepository bibliotecaRepository,
      UserRepository usuarioRepository,
      RazonCertificadoRepository razonCertificadoRepository,
      NotificacionService notificacionService, AuditoriaService auditoriaService) {
    this.solicitudRepository = solicitudRepository;
    this.bibliotecaRepository = bibliotecaRepository;
    this.usuarioRepository = usuarioRepository;
    this.razonCertificadoRepository = razonCertificadoRepository;
    this.notificacionService = notificacionService;
    this.auditoriaService = auditoriaService;
  }

  // =====================================================
  // CREAR SOLICITUD
  // =====================================================
  @Transactional
  public SolicitudCertificadoResponse crearSolicitud(
      SolicitudCertificadoRequest request,
      Long solicitanteId,
      Collection<? extends GrantedAuthority> authorities) {

    Biblioteca biblioteca = bibliotecaRepository.findById(
        request.getBibliotecaId())
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada"));

    RazonCertificado razon = razonCertificadoRepository
        .findById(request.getRazonCertificadoId())
        .orElseThrow(() -> new ResourceNotFoundException("Razón no encontrada"));
    // Validar que la razón del certificado esté activa
    if (!Boolean.TRUE.equals(razon.getActivo())) {
      throw new BusinessException(
          "No se puede crear una solicitud con una razón de certificado inactiva");
    }
    if (razon.getBiblioteca() != null &&
        !razon.getBiblioteca().getIdBiblioteca()
            .equals(biblioteca.getIdBiblioteca())) {

      throw new BusinessException(
          "Esta razón no está disponible para la biblioteca seleccionada");
    }

    boolean yaTieneSolicitudPendiente = solicitudRepository
        .existsByCiAndBiblioteca_IdBibliotecaAndRazonCertificado_IdRazonAndEstado(
            request.getCi(),
            biblioteca.getIdBiblioteca(),
            razon.getIdRazon(),
            EstadoSolicitud.PENDIENTE);

    if (yaTieneSolicitudPendiente) {
      throw new BusinessException(
          "El usuario ya tiene una solicitud pendiente para esta razón en esta biblioteca. "
              +
              "Debe esperar a que sea procesada antes de realizar otra.");
    }

    SolicitudCertificado solicitud = new SolicitudCertificado();

    solicitud.setBiblioteca(biblioteca);

    // intentar vincular usuario si existe
    Optional<Usuario> usuarioOpt = usuarioRepository.findByPersona_Ci(request.getCi());

    usuarioOpt.ifPresent(solicitud::setUsuario);
    solicitud.setBiblioteca(biblioteca);

    solicitud.setNombres(request.getNombres());
    solicitud.setApellidos(request.getApellidos());
    solicitud.setCi(request.getCi());
    solicitud.setMatricula(request.getMatricula());
    solicitud.setEmail(request.getEmail());
    solicitud.setTelefono(request.getTelefono());
    solicitud.setRazonCertificado(razon);
    solicitud.setDescripcion(request.getDescripcion());

    solicitud.setEstado(EstadoSolicitud.PENDIENTE);
    solicitud.setFechaSolicitud(LocalDateTime.now());
    solicitud.setAtendidoPor(null);
    SolicitudCertificado saved = solicitudRepository.save(solicitud);
    auditoriaService.registrar(
        AuditoriaAcciones.CREAR_SOLICITUD_CERTIFICADO,
        AuditoriaTablas.SOLICITUDES_CERTIFICADO,
        saved.getId(),
        null,
        mapAuditoria(saved), request.getBibliotecaId());
    enviarNotificacionesEncargados(saved, biblioteca);
    return mapToResponse(saved);
  }

  // =====================================================
  // LISTAR POR BIBLIOTECA
  // =====================================================
  @Transactional(readOnly = true)
  public List<SolicitudCertificadoResponse> listarPorBiblioteca(
      Long bibliotecaId,
      EstadoSolicitud estado,
      Long solicitanteId,
      Collection<? extends GrantedAuthority> authorities) {

    List<SolicitudCertificado> lista;

    if (estado != null) {
      lista = solicitudRepository
          .findByBiblioteca_IdBibliotecaAndEstado(
              bibliotecaId,
              estado);
    } else {
      lista = solicitudRepository
          .findByBiblioteca_IdBiblioteca(bibliotecaId);
    }

    return lista.stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  // =====================================================
  // OBTENER POR ID
  // =====================================================
  @Transactional(readOnly = true)
  public SolicitudCertificadoResponse obtenerPorId(
      Long id,
      Long solicitanteId,
      Collection<? extends GrantedAuthority> authorities) {

    SolicitudCertificado solicitud = solicitudRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException(
            "Solicitud no encontrada"));

    boolean esAdminOrBibliotecario = authorities.stream()
        .anyMatch(authority -> Set.of(
            "ROLE_ADMIN",
            "ROLE_BIBLIOTECARIO",
            "ROLE_AUXILIAR").contains(authority.getAuthority()));

    Usuario usuario = solicitud.getUsuario();

    boolean esPropietario = usuario != null
        && Objects.equals(usuario.getId_usuario(), solicitanteId);

    if (!esPropietario && !esAdminOrBibliotecario) {
      throw new AccessDeniedException(
          "No tienes permisos para consultar esta solicitud");
    }

    return mapToResponse(solicitud);
  }

  // =====================================================
  // APROBAR
  // =====================================================
  @Transactional
  public SolicitudCertificadoResponse aprobarSolicitud(
      Long id,
      String observacion,
      Long solicitanteId,
      Collection<? extends GrantedAuthority> authorities) {

    // Buscar solicitud
    SolicitudCertificado solicitud = solicitudRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException(
            "Solicitud no encontrada"));

    // Validar que esté pendiente
    validarSolicitudPendiente(solicitud);

    // Cargar bibliotecario que atiende
    Usuario bibliotecario = usuarioRepository.findById(solicitanteId)
        .orElseThrow(() -> new ResourceNotFoundException(
            "Usuario no encontrado"));

    // Guardar valores anteriores para auditoría
    Map<String, Object> valoresAnteriores = mapAuditoria(solicitud);

    // Actualizar solicitud
    solicitud.setEstado(EstadoSolicitud.APROBADA);
    solicitud.setFechaRespuesta(LocalDateTime.now());
    solicitud.setObservacionRespuesta(observacion);
    solicitud.setAtendidoPor(bibliotecario);

    SolicitudCertificado actualizada = solicitudRepository.save(solicitud);

    // Registrar auditoría
    auditoriaService.registrar(
        AuditoriaAcciones.APROBAR_SOLICITUD_CERTIFICADO,
        AuditoriaTablas.SOLICITUDES_CERTIFICADO,
        actualizada.getId(),
        valoresAnteriores,
        mapAuditoria(actualizada), solicitud.getBiblioteca().getIdBiblioteca());

    // Preparar notificación al solicitante
    String email = actualizada.getEmail();

    if (email != null && !email.isBlank()) {

      String mensaje = """
          Estimado/a %s %s:

          Le informamos que su solicitud de certificado ha sido APROBADA.

          Observación: %s

          Gracias por utilizar los servicios de nuestra biblioteca.
          """.formatted(
          actualizada.getNombres(),
          actualizada.getApellidos(),
          observacion != null && !observacion.isBlank()
              ? observacion
              : "Sin observaciones");

      try {
        notificacionService.crearYEnviarExterna(
            new CrearNotificacionRequest(
                null,
                TipoNotificacion.CERTIFICADO,
                "Solicitud de certificado aprobada",
                mensaje,
                CanalNotificacion.EMAIL,
                actualizada.getId(),
                "SOLICITUD_CERTIFICADO"));

      } catch (Exception e) {
        log.warn(
            "No se pudo registrar/enviar notificación al solicitante de la solicitud {}",
            actualizada.getId(),
            e);
      }
    } else {
      log.warn(
          "La solicitud {} no tiene correo registrado. No se enviará notificación.",
          actualizada.getId());
    }

    return mapToResponse(actualizada);
  }

  // =====================================================
  // RECHAZAR
  // =====================================================
  @Transactional
  public SolicitudCertificadoResponse rechazarSolicitud(
      Long id,
      String observacion,
      Long solicitanteId,
      Collection<? extends GrantedAuthority> authorities) {

    SolicitudCertificado solicitud = solicitudRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException(
            "Solicitud no encontrada"));
    // Validar que la solicitud esté pendiente
    validarSolicitudPendiente(solicitud);
    Usuario bibliotecario = usuarioRepository.findById(solicitanteId)
        .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
    Map<String, Object> valoresAnteriores = mapAuditoria(solicitud);

    solicitud.setEstado(EstadoSolicitud.RECHAZADA);
    solicitud.setFechaRespuesta(LocalDateTime.now());
    solicitud.setObservacionRespuesta(observacion);
    solicitud.setAtendidoPor(bibliotecario);

    SolicitudCertificado actualizada = solicitudRepository.save(solicitud);

    auditoriaService.registrar(
        AuditoriaAcciones.RECHAZAR_SOLICITUD_CERTIFICADO,
        AuditoriaTablas.SOLICITUDES_CERTIFICADO,
        actualizada.getId(),
        valoresAnteriores,
        mapAuditoria(actualizada), solicitud.getBiblioteca().getIdBiblioteca());
    String email = actualizada.getEmail();

    if (email != null && !email.isBlank()) {

      String mensaje = """
          Estimado/a %s %s:

          Le informamos que su solicitud de certificado ha sido RECHAZADA.

          Observación: %s

          Gracias por utilizar los servicios de nuestra biblioteca.
          """.formatted(
          actualizada.getNombres(),
          actualizada.getApellidos(),
          observacion != null && !observacion.isBlank()
              ? observacion
              : "Sin observaciones");

      try {
        notificacionService.crearYEnviarExterna(
            new CrearNotificacionRequest(
                null,
                TipoNotificacion.CERTIFICADO,
                "Solicitud de certificado RECHAZADA",
                mensaje,
                CanalNotificacion.EMAIL,
                actualizada.getId(),
                "SOLICITUD_CERTIFICADO"));

      } catch (Exception e) {
        log.warn(
            "No se pudo registrar/enviar notificación al solicitante de la solicitud {}",
            actualizada.getId(),
            e);
      }
    } else {
      log.warn(
          "La solicitud {} no tiene correo registrado. No se enviará notificación.",
          actualizada.getId());
    }

    return mapToResponse(actualizada);
  }

  // =====================================================
  // MIS SOLICITUDES (para el estudiante)
  // =====================================================
  @Transactional(readOnly = true)
  public Page<SolicitudCertificadoResponse> obtenerMisSolicitudes(
      Long usuarioId,
      Pageable pageable) {

    if (usuarioId == null) {
      throw new BusinessException("Usuario no autenticado");
    }

    Page<SolicitudCertificado> solicitudes = solicitudRepository
        .findByUsuario_IdUsuario(usuarioId, pageable);

    return solicitudes.map(this::mapToResponse);
  }

  // =====================================================
  // TODAS LAS SOLICITUDES (solo ADMIN)
  // =====================================================
  @Transactional(readOnly = true)
  public Page<SolicitudCertificadoResponse> listarTodasLasSolicitudes(Pageable pageable) {

    Page<SolicitudCertificado> solicitudes = solicitudRepository
        .findAll(pageable);

    return solicitudes.map(this::mapToResponse);
  }

  private void enviarNotificacionesEncargados(SolicitudCertificado solicitud,
      Biblioteca biblioteca) {

    // Nombre del solicitante (funciona tanto si está registrado como si no)
    String nombreSolicitante = solicitud.getUsuario() != null
        ? solicitud.getUsuario().getPersona().getApellido_pat() + " " +
            solicitud.getUsuario().getPersona().getNombre()
        : solicitud.getNombres() + " " + solicitud.getApellidos();

    // String idSolicitante = solicitud.getUsuario() != null
    // ? solicitud.getUsuario().getId_usuario().toString()
    // : solicitud.getCi();

    // Razón del certificado
    String nombreRazon = solicitud.getRazonCertificado() != null
        ? solicitud.getRazonCertificado().getNombre()
        : ""; // fallback por si acaso

    String asunto = "Nueva solicitud de Certificado No Deuda";
    String ciSolicitante = solicitud.getUsuario() != null
        ? solicitud.getUsuario().getPersona().getCi()
        : solicitud.getCi();

    String mensaje = String.format("""
        Se ha recibido una nueva solicitud de Certificado de No Deuda.

        Solicitante: %s
        CI: %s
        Razón: %s
        Biblioteca: %s

        Descripción: %s
        Por favor revisar y procesar la solicitud.""",

        nombreSolicitante,
        ciSolicitante,
        nombreRazon,
        biblioteca.getNombre(),
        StringUtils.hasText(solicitud.getDescripcion())
            ? solicitud.getDescripcion()
            : "Sin descripción");

    // Obtener todos los encargados de la biblioteca
    for (BibliotecaEncargado encargado : biblioteca.getEncargados()) {
      // Ignorar asignaciones inactivas o con contrato finalizado
      if (!Boolean.TRUE.equals(encargado.getActivo())
          || encargado.getFechaFin() != null) {
        continue;
      }

      // Filtrar los roles permitidos
      if (encargado.getRolEncargado() != RolEncargado.PRINCIPAL
          && encargado.getRolEncargado() != RolEncargado.AUXILIAR) {
        continue;
      }

      Usuario usuarioEncargado = encargado.getUsuario();

      // Filtrar solo quienes tengan ROLE_BIBLIOTECARIO o ROLE_AUXILIAR
      if (encargado.getRolEncargado() == RolEncargado.PRINCIPAL ||
          encargado.getRolEncargado() == RolEncargado.AUXILIAR) {

        CrearNotificacionRequest notifRequest = new CrearNotificacionRequest(
            usuarioEncargado.getId_usuario(),
            TipoNotificacion.CERTIFICADO, // Puedes crear SOLICITUD_CERTIFICADO
                                          // después
            asunto,
            mensaje,
            null, // canal
            solicitud.getId(), // idReferencia
            "SOLICITUD_CERTIFICADO" // tipoReferencia
        );

        try {
          notificacionService.crearEnCanales(notifRequest, CANALES_AVISO);
        } catch (Exception e) {
          log.warn("No se pudo crear notificación para usuario {}",
              usuarioEncargado.getId_usuario(), e);
        }
      }
    }
  }

  private void validarSolicitudPendiente(SolicitudCertificado solicitud) {
    if (solicitud.getEstado() != EstadoSolicitud.PENDIENTE) {
      throw new BusinessException(
          "Solo se pueden aprobar o rechazar solicitudes pendientes");
    }
  }

  // =====================================================
  // MAPPER
  // =====================================================
  private SolicitudCertificadoResponse mapToResponse(
      SolicitudCertificado solicitud) {

    SolicitudCertificadoResponse response = new SolicitudCertificadoResponse();

    response.setId(solicitud.getId());
    response.setNombres(solicitud.getNombres());
    response.setApellidos(solicitud.getApellidos());
    response.setCi(solicitud.getCi());
    response.setMatricula(solicitud.getMatricula());
    // response.setUsuarioId(solicitud.getUsuario().getId_usuario());
    response.setUsuarioId(
        solicitud.getUsuario() != null
            ? solicitud.getUsuario().getId_usuario()
            : null);
    response.setEmail(solicitud.getEmail());
    response.setTelefono(solicitud.getTelefono());
    response.setBibliotecaId(solicitud.getBiblioteca().getIdBiblioteca());
    response.setBibliotecaNombre(
        solicitud.getBiblioteca().getNombre());

    response.setRazonId(solicitud.getRazonCertificado().getIdRazon());
    response.setRazonNombre(solicitud.getRazonCertificado().getNombre());
    response.setRequisitos(solicitud.getRazonCertificado().getRequisitos());
    response.setDescripcion(solicitud.getDescripcion());

    response.setEstado(
        solicitud.getEstado().name());

    response.setFechaSolicitud(
        solicitud.getFechaSolicitud());

    response.setFechaRespuesta(
        solicitud.getFechaRespuesta());

    response.setObservacionRespuesta(
        solicitud.getObservacionRespuesta());
    if (solicitud.getAtendidoPor() != null) {
      response.setAtendidoPorId(solicitud.getAtendidoPor().getId_usuario());
      response.setAtendidoPorNombre(solicitud.getAtendidoPor().getPersona().getApellido_pat() + " "
          + solicitud.getAtendidoPor().getPersona().getNombre()); // o como tengas el
                                                                  // nombre
    }
    return response;
  }

  private Map<String, Object> mapAuditoria(SolicitudCertificado solicitud) {
    Map<String, Object> datos = new LinkedHashMap<>();

    datos.put("id", solicitud.getId());
    datos.put("estado", solicitud.getEstado() != null
        ? solicitud.getEstado().name()
        : null);
    datos.put("bibliotecaId", solicitud.getBiblioteca() != null
        ? solicitud.getBiblioteca().getIdBiblioteca()
        : null);
    datos.put("razonCertificadoId", solicitud.getRazonCertificado() != null
        ? solicitud.getRazonCertificado().getIdRazon()
        : null);
    datos.put("usuarioId", solicitud.getUsuario() != null
        ? solicitud.getUsuario().getId_usuario()
        : null);
    datos.put("fechaSolicitud", solicitud.getFechaSolicitud());
    datos.put("fechaRespuesta", solicitud.getFechaRespuesta());
    datos.put("atendidoPorId", solicitud.getAtendidoPor() != null
        ? solicitud.getAtendidoPor().getId_usuario()
        : null);
    datos.put("observacionRespuesta", solicitud.getObservacionRespuesta());

    return datos;
  }
}
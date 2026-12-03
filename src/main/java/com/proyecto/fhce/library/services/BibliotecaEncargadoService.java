package com.proyecto.fhce.library.services;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.proyecto.fhce.library.constant.AuditoriaAcciones;
import com.proyecto.fhce.library.constant.AuditoriaTablas;
import com.proyecto.fhce.library.dto.request.AsignarEncargadoRequest;
import com.proyecto.fhce.library.dto.response.BibliotecaEncargadoResponse;
import com.proyecto.fhce.library.dto.response.users.UsuarioSimpleResponse;
import com.proyecto.fhce.library.entities.Biblioteca;
import com.proyecto.fhce.library.entities.BibliotecaEncargado;
import com.proyecto.fhce.library.entities.Usuario;
import com.proyecto.fhce.library.enums.RolEncargado;
import com.proyecto.fhce.library.exception.BusinessException;
import com.proyecto.fhce.library.exception.DuplicateResourceException;
import com.proyecto.fhce.library.exception.ResourceNotFoundException;
import com.proyecto.fhce.library.repositories.BibliotecaEncargadoRepository;
import com.proyecto.fhce.library.repositories.BibliotecaRepository;
import com.proyecto.fhce.library.repositories.RoleRepository;
import com.proyecto.fhce.library.repositories.UserRepository;

@Service
public class BibliotecaEncargadoService {

  private final BibliotecaEncargadoRepository encargadoRepository;
  private final BibliotecaRepository bibliotecaRepository;
  private final UserRepository usuarioRepository;
  private final RoleRepository roleRepository;
  private final AuditoriaService auditoriaService;

  public BibliotecaEncargadoService(BibliotecaEncargadoRepository encargadoRepository,
      BibliotecaRepository bibliotecaRepository, UserRepository usuarioRepository, RoleRepository roleRepository,
      AuditoriaService auditoriaService) {
    this.encargadoRepository = encargadoRepository;
    this.bibliotecaRepository = bibliotecaRepository;
    this.usuarioRepository = usuarioRepository;
    this.roleRepository = roleRepository;
    this.auditoriaService = auditoriaService;
  }

  @Transactional
  public BibliotecaEncargadoResponse asignarEncargado(Long bibliotecaId, AsignarEncargadoRequest request) {
    Biblioteca biblioteca = bibliotecaRepository.findById(bibliotecaId)
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada"));

    Usuario usuario = usuarioRepository.findById(request.getUsuarioId())
        .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));

    // Validar que el usuario tenga rol apropiado
    boolean tieneRol = usuario.getRoles().stream()
        .anyMatch(r -> r.getName().equals("ROLE_BIBLIOTECARIO") || r.getName().equals("ROLE_ADMIN"));
    if (!tieneRol) {
      throw new BusinessException("El usuario debe tener rol BIBLIOTECARIO o ADMIN");
    }

    // Evitar duplicado activo
    if (encargadoRepository.existsByBiblioteca_IdBibliotecaAndUsuario_IdUsuarioAndActivoTrue(
        bibliotecaId, request.getUsuarioId())) {
      throw new DuplicateResourceException("El usuario ya es encargado activo de esta biblioteca");
    }

    // Si se asigna PRINCIPAL, verificar que no haya otro principal activo
    if (request.getRolEncargado() == RolEncargado.PRINCIPAL) {
      encargadoRepository.findEncargadoPrincipal(bibliotecaId, RolEncargado.PRINCIPAL)
          .ifPresent(actual -> {
            throw new BusinessException(
                "Ya existe un encargado PRINCIPAL. Desasígnalo antes de asignar uno nuevo.");
          });
    }

    BibliotecaEncargado encargado = new BibliotecaEncargado();
    encargado.setBiblioteca(biblioteca);
    encargado.setUsuario(usuario);
    encargado.setRolEncargado(request.getRolEncargado());
    encargado.setFechaAsignacion(LocalDateTime.now());
    encargado.setActivo(true);

    BibliotecaEncargado guardado = encargadoRepository.save(encargado);

    auditoriaService.registrar(
        AuditoriaAcciones.ASIGNAR_ENCARGADO,
        AuditoriaTablas.BIBLIOTECA_ENCARGADOS,
        guardado.getId(),
        null,
        String.format(
            "Encargado asignado. Biblioteca: %s (ID: %d), usuario: %s (ID: %d), rol: %s",
            biblioteca.getNombre(),
            bibliotecaId,
            usuario.getUsername(),
            usuario.getId_usuario(),
            guardado.getRolEncargado()),
        bibliotecaId);

    return mapToResponse(guardado);
  }

  @Transactional
  public void removerEncargado(Long bibliotecaId, Long usuarioId) {
    Biblioteca biblioteca = bibliotecaRepository.findById(bibliotecaId)
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada"));
    BibliotecaEncargado encargado = encargadoRepository
        .findByBiblioteca_IdBibliotecaAndUsuario_IdUsuarioAndActivoTrue(bibliotecaId, usuarioId)
        .orElseThrow(() -> new ResourceNotFoundException(
            "El usuario no es encargado activo de esta biblioteca"));
    // Obtener usuario actual (desde SecurityContext)
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof UserDetails) {
      UserDetails userDetails = (UserDetails) auth.getPrincipal();
      Usuario usuario = usuarioRepository.findByUsername(userDetails.getUsername()).orElse(null);

      boolean esBibliotecario = usuario.getRoles().stream()
          .anyMatch(r -> r.getName().equals("ROLE_BIBLIOTECARIO"));

      if (esBibliotecario) {
        boolean yaAsignado = biblioteca.getEncargados().stream()
            .anyMatch(be -> be.getUsuario().getId_usuario().equals(usuario.getId_usuario()) && be.getActivo());
        if (!yaAsignado) {
          throw new BusinessException("Solo puedes remover auxiliares a la biblioteca a la que perteneces.");
        }
      }
    }

    // Soft delete: desactivar, no borrar
    Usuario usuario = encargado.getUsuario();
    // 1. Desactivar encargado
    encargadoRepository.desactivarEncargado(bibliotecaId, usuarioId, LocalDateTime.now());

    // 2. Verificar si era AUXILIAR
    boolean eraAuxiliar = encargado.getRolEncargado() == RolEncargado.AUXILIAR;

    if (eraAuxiliar) {

      // 3. Verificar si aún tiene otras bibliotecas activas
      boolean tieneOtrosEncargos = encargadoRepository
          .existsByUsuario_IdUsuarioAndActivoTrue(usuarioId);

      // 4. Si ya no tiene ninguno → quitar ROLE_AUXILIAR
      if (!tieneOtrosEncargos) {

        roleRepository.findByName("ROLE_AUXILIAR")
            .orElseThrow(() -> new ResourceNotFoundException("Rol AUXILIAR no encontrado"));

        usuario.getRoles().removeIf(r -> r.getName().equals("ROLE_AUXILIAR"));

        usuarioRepository.save(usuario);
      }
    }
    auditoriaService.registrar(
        AuditoriaAcciones.REMOVER_ENCARGADO,
        AuditoriaTablas.BIBLIOTECA_ENCARGADOS,
        encargado.getId(),
        "Encargado activo",
        String.format(
            "Encargado desactivado. Biblioteca ID: %d, usuario: %s (ID: %d), rol: %s",
            bibliotecaId,
            usuario.getUsername(),
            usuarioId,
            encargado.getRolEncargado()),
        bibliotecaId);
  }

  @Transactional(readOnly = true)
  public List<BibliotecaEncargadoResponse> findEncargadosByBiblioteca(Long bibliotecaId) {
    if (!bibliotecaRepository.existsById(bibliotecaId)) {
      throw new ResourceNotFoundException("Biblioteca no encontrada");
    }
    return encargadoRepository.findEncargadosActivosConDetalle(bibliotecaId)
        .stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true)
  public List<BibliotecaEncargadoResponse> findBibliotecasByEncargado(Long usuarioId) {
    return encargadoRepository.findByUsuario_IdUsuarioAndActivoTrue(usuarioId)
        .stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  private BibliotecaEncargadoResponse mapToResponse(BibliotecaEncargado be) {
    BibliotecaEncargadoResponse response = new BibliotecaEncargadoResponse();
    response.setId(be.getId());
    response.setRolEncargado(be.getRolEncargado());
    response.setFechaAsignacion(be.getFechaAsignacion());
    response.setActivo(be.getActivo());

    UsuarioSimpleResponse u = new UsuarioSimpleResponse();
    u.setId_usuario(be.getUsuario().getId_usuario());
    u.setUsername(be.getUsuario().getUsername());
    u.setNombreCompleto(
        be.getUsuario().getPersona().getNombre() + " " +
            be.getUsuario().getPersona().getApellido_pat());
    response.setUsuario(u);

    return response;
  }
}
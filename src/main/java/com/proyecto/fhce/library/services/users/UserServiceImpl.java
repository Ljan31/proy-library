package com.proyecto.fhce.library.services.users;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.proyecto.fhce.library.constant.AuditoriaAcciones;
import com.proyecto.fhce.library.constant.AuditoriaTablas;
import com.proyecto.fhce.library.dto.request.users.ChangePasswordRequest;
import com.proyecto.fhce.library.dto.request.users.RegisterRequest;
import com.proyecto.fhce.library.dto.request.users.RegisterRequestEst;
import com.proyecto.fhce.library.dto.request.users.UsuarioCarreraRequestEst;
import com.proyecto.fhce.library.dto.request.users.UsuarioUpdateRequest;
import com.proyecto.fhce.library.dto.response.CarreraSimpleResponse;
import com.proyecto.fhce.library.dto.response.library.BibliotecaResponse;
import com.proyecto.fhce.library.dto.response.users.AdminResetPasswordResponse;
import com.proyecto.fhce.library.dto.response.users.PersonaResponse;
import com.proyecto.fhce.library.dto.response.users.RoleSimpleResponse;
import com.proyecto.fhce.library.dto.response.users.UsuarioCarreraResponse;
import com.proyecto.fhce.library.dto.response.users.UsuarioResponse;
import com.proyecto.fhce.library.dto.response.users.UsuarioSimpleResponse;
import com.proyecto.fhce.library.entities.Biblioteca;
import com.proyecto.fhce.library.entities.BibliotecaEncargado;
import com.proyecto.fhce.library.entities.Carrera;
import com.proyecto.fhce.library.entities.Persona;
import com.proyecto.fhce.library.entities.Role;
import com.proyecto.fhce.library.entities.Usuario;
import com.proyecto.fhce.library.entities.UsuarioCarrera;
import com.proyecto.fhce.library.exception.BadRequestException;
import com.proyecto.fhce.library.exception.BusinessException;
import com.proyecto.fhce.library.exception.DuplicateResourceException;
import com.proyecto.fhce.library.exception.ResourceNotFoundException;
import com.proyecto.fhce.library.repositories.BibliotecaEncargadoRepository;
import com.proyecto.fhce.library.repositories.CarreraRepository;
import com.proyecto.fhce.library.repositories.PersonaRepository;
import com.proyecto.fhce.library.repositories.PrestamoRepository;
import com.proyecto.fhce.library.repositories.RoleRepository;
import com.proyecto.fhce.library.repositories.UserRepository;
import com.proyecto.fhce.library.services.AuditoriaService;

@Service
@Transactional
public class UserServiceImpl implements UserService {

  private final UserRepository usuarioRepository;
  private final PersonaService personaService;
  private final PersonaRepository personaRepository;
  private final RoleRepository roleRepository;
  private final BibliotecaEncargadoRepository bibliotecaEncargadoRepository;
  private final CarreraRepository carreraRepository;
  private final PasswordEncoder passwordEncoder;
  private final PrestamoRepository prestamoRepository;
  private final AuditoriaService auditoriaService;

  public UserServiceImpl(UserRepository usuarioRepository, PersonaService personaService,
      PersonaRepository personaRepository, RoleRepository roleRepository,
      BibliotecaEncargadoRepository bibliotecaEncargadoRepository, CarreraRepository carreraRepository,
      PasswordEncoder passwordEncoder, PrestamoRepository prestamoRepository, AuditoriaService auditoriaService) {
    this.usuarioRepository = usuarioRepository;
    this.personaService = personaService;
    this.personaRepository = personaRepository;
    this.roleRepository = roleRepository;
    this.bibliotecaEncargadoRepository = bibliotecaEncargadoRepository;
    this.carreraRepository = carreraRepository;
    this.passwordEncoder = passwordEncoder;
    this.prestamoRepository = prestamoRepository;
    this.auditoriaService = auditoriaService;
  }

  public UsuarioResponse create(RegisterRequest request) {
    if (usuarioRepository.existsByUsername(request.getUsername())) {
      throw new DuplicateResourceException("Username ya existe: " + request.getUsername());
    }

    // Crear persona
    PersonaResponse personaResponse = personaService.create(request.getPersona());
    // Persona persona = new Persona();
    // persona.setId_persona(personaResponse.getId_persona());
    Persona persona = personaRepository.findById(personaResponse.getId_persona())
        .orElseThrow(() -> new RuntimeException("Persona no encontrada"));

    // Crear usuario
    Usuario usuario = new Usuario();
    usuario.setUsername(request.getUsername());
    usuario.setPassword(passwordEncoder.encode(request.getPassword()));
    usuario.setEnabled(true);
    usuario.setPersona(persona);

    // Asignar roles
    Set<Role> roles = new HashSet<>();
    if (request.getRoleIds() != null && !request.getRoleIds().isEmpty()) {
      roles = request.getRoleIds().stream()
          .map(roleId -> roleRepository.findById(roleId)
              .orElseThrow(() -> new ResourceNotFoundException("Rol no encontrado: " + roleId)))
          .collect(Collectors.toSet());
    } else {
      // Asignar rol por defecto (ESTUDIANTE)
      Role defaultRole = roleRepository.findByName("ROLE_ESTUDIANTE")
          .orElseThrow(() -> new ResourceNotFoundException("Rol por defecto no encontrado"));
      roles.add(defaultRole);
    }
    usuario.setRoles(roles);

    Usuario saved = usuarioRepository.save(usuario);
    UsuarioResponse response = mapToResponse(saved);
    auditoriaService.registrar(
        AuditoriaAcciones.CREAR_USUARIO,
        AuditoriaTablas.USUARIOS,
        saved.getId_usuario(),
        null,
        response, null);

    return mapToResponse(saved);
  }

  public UsuarioResponse createEst(RegisterRequestEst request) {
    if (usuarioRepository.existsByUsername(request.getUsername())) {
      throw new DuplicateResourceException("Username ya existe: " + request.getUsername());
    }

    // Crear persona
    PersonaResponse personaResponse = personaService.create(request.getPersona());
    // Persona persona = new Persona();
    // persona.setId_persona(personaResponse.getId_persona());
    Persona persona = personaRepository.findById(personaResponse.getId_persona())
        .orElseThrow(() -> new RuntimeException("Persona no encontrada"));

    // Crear usuario
    Usuario usuario = new Usuario();
    usuario.setUsername(request.getUsername());
    usuario.setPassword(passwordEncoder.encode(request.getPassword()));
    usuario.setEnabled(true);
    usuario.setPersona(persona);

    // Asignar roles
    Set<Role> roles = new HashSet<>();
    Role defaultRole = roleRepository.findByName("ROLE_ESTUDIANTE")
        .orElseThrow(() -> new ResourceNotFoundException("Rol por defecto no encontrado"));
    roles.add(defaultRole);
    usuario.setRoles(roles);

    Usuario saved = usuarioRepository.save(usuario);
    // if (request.getUserCarreras() != null &&
    // !request.getUserCarreras().isEmpty()) {

    // for (UsuarioCarreraRequestEst ucReq : request.getUserCarreras()) {

    // UsuarioCarreraRequest carreraRequest = new UsuarioCarreraRequest();
    // carreraRequest.setUsuarioId(saved.getId_usuario());
    // carreraRequest.setCarreraId(ucReq.getCarreraId());
    // carreraRequest.setMatricula(ucReq.getMatricula());

    // userCarreraService.asignarCarrera(carreraRequest);
    // }
    // }
    if (request.getUserCarreras() != null && !request.getUserCarreras().isEmpty()) {

      Set<UsuarioCarrera> carreras = new HashSet<>();
      Set<Long> carrerasIds = new HashSet<>();
      for (UsuarioCarreraRequestEst ucReq : request.getUserCarreras()) {
        if (!carrerasIds.add(ucReq.getCarreraId())) {
          throw new DuplicateResourceException(
              "Carrera duplicada en el request: " + ucReq.getCarreraId());
        }
        Carrera carrera = carreraRepository.findById(ucReq.getCarreraId())
            .orElseThrow(() -> new RuntimeException("Carrera no encontrada"));

        UsuarioCarrera uc = new UsuarioCarrera();
        uc.setUsuario(saved);
        uc.setCarrera(carrera);
        uc.setMatricula(ucReq.getMatricula());

        carreras.add(uc);
      }
      saved.setCarreras(carreras);
    }

    usuarioRepository.save(saved);

    UsuarioResponse response = mapToResponse(saved);

    auditoriaService.registrar(
        AuditoriaAcciones.CREAR_EST,
        AuditoriaTablas.USUARIOS,
        saved.getId_usuario(),
        null,
        response, null);
    return mapToResponse(saved);
  }

  public UsuarioResponse update(Long id, UsuarioUpdateRequest request) {
    Usuario usuario = usuarioRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con id: " + id));
    UsuarioResponse valoresAnteriores = mapToResponse(usuario);

    Persona persona = usuario.getPersona();

    // Validar CI único si cambió
    if (!Objects.equals(persona.getCi(), request.getCi()) &&
        personaRepository.existsByCi(request.getCi())) {
      throw new DuplicateResourceException(
          "Ya existe una persona con CI: " + request.getCi());
    }

    // Validar email único si cambió
    if (request.getEmail() != null &&
        !request.getEmail().equals(persona.getEmail()) &&
        personaRepository.existsByEmail(request.getEmail())) {
      throw new DuplicateResourceException("Ya existe una persona con email: " + request.getEmail());
    }

    if (request.getNombre() != null)
      persona.setNombre(request.getNombre());
    if (request.getApellido_pat() != null)
      persona.setApellido_pat(request.getApellido_pat());
    if (request.getApellido_mat() != null)
      persona.setApellido_mat(request.getApellido_mat());
    if (request.getCelular() != null)
      persona.setCelular(request.getCelular());
    if (request.getEmail() != null)
      persona.setEmail(request.getEmail());
    if (request.getEnabled() != null)
      usuario.setEnabled(request.getEnabled());
    if (request.getCi() != null)
      persona.setCi(request.getCi());
    if (request.getUsername() != null) {
      usuario.setUsername(request.getUsername());
    }
    Usuario updated = usuarioRepository.save(usuario);
    UsuarioResponse valoresNuevos = mapToResponse(updated);

    auditoriaService.registrar(
        AuditoriaAcciones.ACTUALIZAR_USUARIO,
        AuditoriaTablas.USUARIOS,
        updated.getId_usuario(),
        valoresAnteriores,
        valoresNuevos, null);

    return mapToResponse(updated);
  }

  public void changePassword(String username, ChangePasswordRequest request) {
    Usuario usuario = usuarioRepository.findByUsername(username)
        .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + username));

    if (!passwordEncoder.matches(request.getCurrentPassword(), usuario.getPassword())) {
      throw new BadRequestException("Password actual incorrecto");
    }

    if (!request.getNewPassword().equals(request.getConfirmPassword())) {
      throw new BadRequestException("Los passwords no coinciden");
    }

    usuario.setPassword(passwordEncoder.encode(request.getNewPassword()));
    usuarioRepository.save(usuario);

    auditoriaService.registrar(
        AuditoriaAcciones.CAMBIAR_PASSWORD,
        AuditoriaTablas.USUARIOS,
        usuario.getId_usuario(),
        null,
        "El usuario cambió su contraseña", null);
  }

  @Override
  public AdminResetPasswordResponse adminResetPassword(Long userId) {

    Usuario usuario = usuarioRepository.findById(userId)
        .orElseThrow(() -> new ResourceNotFoundException(
            "Usuario no encontrado con id: " + userId));

    // Evitar resetear admins (opcional pero recomendado)
    boolean isAdmin = usuario.getRoles()
        .stream()
        .anyMatch(role -> role.getName().equals("ROLE_ADMIN"));

    if (isAdmin) {
      throw new BadRequestException(
          "No se puede resetear la contraseña de un administrador");
    }

    // Generar password temporal
    String temporaryPassword = UUID.randomUUID()
        .toString()
        .replace("-", "")
        .substring(0, 8);

    usuario.setPassword(
        passwordEncoder.encode(temporaryPassword));

    // FUTURO:
    // usuario.setMustChangePassword(true);

    usuarioRepository.save(usuario);
    auditoriaService.registrar(
        AuditoriaAcciones.RESTABLECER_PASSWORD,
        AuditoriaTablas.USUARIOS,
        usuario.getId_usuario(),
        null,
        "Un administrador restableció la contraseña del usuario", null);
    return new AdminResetPasswordResponse(temporaryPassword);
  }

  public void toggleEnabled(Long id) {
    Usuario usuario = usuarioRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con id: " + id));
    boolean estadoAnterior = usuario.isEnabled();

    usuario.setEnabled(!usuario.isEnabled());
    Usuario actualizado = usuarioRepository.save(usuario);

    auditoriaService.registrar(
        actualizado.isEnabled() ? AuditoriaAcciones.ACTIVAR_USUARIO : AuditoriaAcciones.DESACTIVAR_USUARIO,
        AuditoriaTablas.USUARIOS,
        actualizado.getId_usuario(),
        estadoAnterior ? "enabled=true" : "enabled=false",
        actualizado.isEnabled() ? "enabled=true" : "enabled=false", null);
  }

  public void delete(Long id) {

    Usuario usuario = usuarioRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + id));
    if (prestamoRepository.existsByUsuario_IdUsuario(id)) {
      throw new BusinessException(
          "No se puede eliminar el usuario porque tiene préstamos registrados");
    }
    if (bibliotecaEncargadoRepository.existsByUsuario_IdUsuario(id)) {
      throw new BusinessException(
          "No se puede eliminar el usuario porque tiene historial como encargado de biblioteca");
    }
    usuario.getRoles().clear();
    UsuarioResponse valoresAnteriores = mapToResponse(usuario);

    usuarioRepository.delete(usuario);
    auditoriaService.registrar(
        AuditoriaAcciones.ELIMINAR_USUARIO,
        AuditoriaTablas.USUARIOS,
        id,
        valoresAnteriores,
        null, null);
  }

  @Transactional(readOnly = true)
  public UsuarioResponse findById(Long id) {
    Usuario usuario = usuarioRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con id: " + id));
    return mapToResponse(usuario);
  }

  @Transactional(readOnly = true)
  public Usuario findEntityById(Long id) {
    return usuarioRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con id: " + id));
  }

  @Transactional(readOnly = true)
  public List<UsuarioResponse> findAll() {
    return usuarioRepository.findAll().stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true)
  public List<UsuarioResponse> findByRoleName(String roleName) {
    String normalizedRole = roleName.startsWith("ROLE_")
        ? roleName
        : "ROLE_" + roleName;
    return usuarioRepository.findByRoleName(normalizedRole).stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true)
  public List<UsuarioResponse> search(String searchTerm) {
    return usuarioRepository.searchUsuarios(searchTerm).stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  private UsuarioResponse mapToResponse(Usuario usuario) {
    UsuarioResponse response = new UsuarioResponse();
    response.setId_usuario(usuario.getId_usuario());
    response.setUsername(usuario.getUsername());
    response.setEnabled(usuario.isEnabled());
    response.setPersona(personaService.findById(usuario.getPersona().getId_persona()));

    Set<RoleSimpleResponse> rolesResponse = usuario.getRoles().stream()
        .map(role -> {
          RoleSimpleResponse r = new RoleSimpleResponse();
          r.setId_role(role.getId_role());
          r.setName(role.getName());
          return r;
        })
        .collect(Collectors.toSet());
    response.setRoles(rolesResponse);
    List<BibliotecaResponse> biblioteca = findBibliotecaByUsuarioId(usuario.getId_usuario());

    response.setBiblioteca(biblioteca);
    response.setUserCarrera(mapCarreras(usuario.getCarreras()));

    return response;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Usuario> findByUsername(String username) {
    return usuarioRepository.findByUsernameForLogin(username);
    // return usuarioRepository.findByUsernameWithPersona(username);
  }

  @Transactional(readOnly = true)
  public List<BibliotecaResponse> findBibliotecaByUsuarioId(Long usuarioId) {

    // return bibliotecaRepository.findByEncargado_IdUsuario(usuarioId)
    return bibliotecaEncargadoRepository
        .findByUsuario_IdUsuarioAndActivoTrue(usuarioId)
        .stream()
        .map(BibliotecaEncargado::getBiblioteca)
        .map(this::mapToBibliotecaResponse)
        .collect(Collectors.toList());

  }

  private BibliotecaResponse mapToBibliotecaResponse(Biblioteca b) {
    BibliotecaResponse response = new BibliotecaResponse();
    response.setId_biblioteca(b.getIdBiblioteca());
    response.setNombre(b.getNombre());
    response.setTipoBiblioteca(b.getTipoBiblioteca());
    response.setEstado(b.getEstado());
    response.setLogoUrl(b.getLogoUrl());
    return response;
  }

  private Set<UsuarioCarreraResponse> mapCarreras(Set<UsuarioCarrera> carreras) {
    if (carreras == null)
      return new HashSet<>();

    return carreras.stream()
        .map(this::mapUsuarioCarreraToResponse)
        .collect(Collectors.toSet());
  }

  private UsuarioCarreraResponse mapUsuarioCarreraToResponse(UsuarioCarrera uc) {

    UsuarioCarreraResponse response = new UsuarioCarreraResponse();

    response.setId(uc.getId());

    // Usuario simple
    UsuarioSimpleResponse usuarioSimple = new UsuarioSimpleResponse();
    usuarioSimple.setId_usuario(uc.getUsuario().getId_usuario());
    usuarioSimple.setUsername(uc.getUsuario().getUsername());
    response.setUsuario(usuarioSimple);

    // Carrera simple
    CarreraSimpleResponse carreraSimple = new CarreraSimpleResponse();
    carreraSimple.setId_carrera(uc.getCarrera().getIdCarrera());
    carreraSimple.setNombre_carrera(uc.getCarrera().getNombre_carrera());
    response.setCarrera(carreraSimple);

    response.setMatricula(uc.getMatricula());
    response.setFechaAsignacion(uc.getFechaAsignacion());

    return response;
  }

}

package com.proyecto.fhce.library.services.library;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.proyecto.fhce.library.constant.AuditoriaAcciones;
import com.proyecto.fhce.library.constant.AuditoriaTablas;
import com.proyecto.fhce.library.dto.request.library.BibliotecaRequest;
import com.proyecto.fhce.library.dto.response.CarreraSimpleResponse;
import com.proyecto.fhce.library.dto.response.library.BibliotecaResponse;
import com.proyecto.fhce.library.dto.response.library.BibliotecaSimpleResponse;
import com.proyecto.fhce.library.dto.response.library.EstadisticasBibliotecaResponse;
import com.proyecto.fhce.library.dto.response.users.EncargadoSimpleResponse;
import com.proyecto.fhce.library.entities.Biblioteca;
import com.proyecto.fhce.library.entities.BibliotecaEncargado;
import com.proyecto.fhce.library.entities.Carrera;
import com.proyecto.fhce.library.entities.Ejemplar;
import com.proyecto.fhce.library.entities.Role;
import com.proyecto.fhce.library.entities.Usuario;
import com.proyecto.fhce.library.enums.EstadoBiblioteca;
import com.proyecto.fhce.library.enums.EstadoEjemplar;
import com.proyecto.fhce.library.enums.RolEncargado;
import com.proyecto.fhce.library.enums.TipoArchivo;
import com.proyecto.fhce.library.enums.TipoBiblioteca;
import com.proyecto.fhce.library.exception.BusinessException;
import com.proyecto.fhce.library.exception.DuplicateResourceException;
import com.proyecto.fhce.library.exception.ResourceNotFoundException;
import com.proyecto.fhce.library.repositories.BibliotecaEncargadoRepository;
import com.proyecto.fhce.library.repositories.BibliotecaRepository;
import com.proyecto.fhce.library.repositories.CarreraRepository;
import com.proyecto.fhce.library.repositories.EjemplarRepository;
import com.proyecto.fhce.library.repositories.RoleRepository;
import com.proyecto.fhce.library.repositories.UserRepository;
import com.proyecto.fhce.library.security.UserDetailsImpl;
import com.proyecto.fhce.library.services.AuditoriaService;

@Service
public class BibliotecaServiceImpl implements BibliotecaService {
  private final BibliotecaRepository bibliotecaRepository;
  private final CarreraRepository carreraRepository;
  private final UserRepository usuarioRepository;
  private final EjemplarRepository ejemplarRepository;
  private final BibliotecaEncargadoRepository encargadoRepository;
  private final RoleRepository roleRepository;
  private final StorageService storageService;
  private final AuditoriaService auditoriaService;

  // @Autowired
  // private PrestamoRepository prestamoRepository;

  // @Autowired
  // private ReservaRepository reservaRepository;

  public BibliotecaServiceImpl(BibliotecaRepository bibliotecaRepository, CarreraRepository carreraRepository,
      UserRepository usuarioRepository, EjemplarRepository ejemplarRepository,
      BibliotecaEncargadoRepository encargadoRepository, RoleRepository roleRepository, StorageService storageService,
      AuditoriaService auditoriaService) {
    this.bibliotecaRepository = bibliotecaRepository;
    this.carreraRepository = carreraRepository;
    this.usuarioRepository = usuarioRepository;
    this.ejemplarRepository = ejemplarRepository;
    this.encargadoRepository = encargadoRepository;
    this.roleRepository = roleRepository;
    this.storageService = storageService;
    this.auditoriaService = auditoriaService;
  }

  @Transactional
  public BibliotecaResponse create(BibliotecaRequest request, MultipartFile logoFile) {
    // Validar nombre único
    if (bibliotecaRepository.existsByNombre(request.getNombre())) {
      throw new DuplicateResourceException("Ya existe una biblioteca con nombre: " +
          request.getNombre());
    }

    Biblioteca biblioteca = new Biblioteca();
    biblioteca.setNombre(request.getNombre());
    biblioteca.setTipoBiblioteca(request.getTipoBiblioteca());
    biblioteca.setDireccion(request.getDireccion());
    biblioteca.setTelefono(request.getTelefono());
    biblioteca.setEmail(request.getEmail());
    biblioteca.setHorario_atencion(request.getHorario_atencion());
    biblioteca.setEstado(request.getEstado() != null ? request.getEstado() : EstadoBiblioteca.ACTIVA);

    // Asignar carrera si es biblioteca de carrera
    if (request.getTipoBiblioteca() == TipoBiblioteca.CARRERA) {
      if (request.getCarreraId() == null) {
        throw new BusinessException("Una biblioteca de carrera debe tener una carrera asignada");
      }

      Carrera carrera = carreraRepository.findById(request.getCarreraId())
          .orElseThrow(() -> new ResourceNotFoundException("Carrera no encontrada"));

      // Validar que no exista ya una biblioteca para esta carrera
      Optional<Biblioteca> existente = bibliotecaRepository
          .findByCarrera_IdCarreraAndTipoBiblioteca(request.getCarreraId(), TipoBiblioteca.CARRERA);
      if (existente.isPresent()) {
        throw new BusinessException("Ya existe una biblioteca de carrera para: " +
            carrera.getNombre_carrera());
      }

      biblioteca.setCarrera(carrera);
    } else if (request.getTipoBiblioteca() == TipoBiblioteca.FACULTATIVA) {
      // Validar que no exista ya una biblioteca facultativa
      Optional<Biblioteca> facultativa = bibliotecaRepository.findBibliotecaFacultativa();
      if (facultativa.isPresent()) {
        throw new BusinessException("Ya existe una biblioteca facultativa");
      }
    }
    if (logoFile != null && !logoFile.isEmpty()) {
      String logoUrl = storageService.guardar(TipoArchivo.LOGOS, logoFile);
      biblioteca.setLogoUrl(logoUrl);
    }
    // Asignar encargado
    asignarEncargados(biblioteca, request.getEncargadosIds());

    Biblioteca saved = bibliotecaRepository.save(biblioteca);

    auditoriaService.registrar(AuditoriaAcciones.CREAR_BIBLIOTECA, AuditoriaTablas.BIBLIOTECAS,
        saved.getId_biblioteca(), null, saved.getNombre(), saved.getId_biblioteca());

    return mapToResponse(saved);
  }

  @Transactional
  public BibliotecaResponse update(Long id, BibliotecaRequest request, MultipartFile logoFile) {
    Biblioteca biblioteca = bibliotecaRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada con id: " + id));
    BibliotecaResponse valoresAnteriores = mapToResponse(biblioteca);
    // Validar nombre único si cambió
    if (!biblioteca.getNombre().equals(request.getNombre()) &&
        bibliotecaRepository.existsByNombre(request.getNombre())) {
      throw new DuplicateResourceException("Ya existe una biblioteca con nombre: " +
          request.getNombre());
    }
    // Actualizar carrera
    if (request.getCarreraId() != null) {
      Carrera carrera = carreraRepository.findById(request.getCarreraId())
          .orElseThrow(() -> new ResourceNotFoundException("Carrera no encontrada"));

      // ❗ Validar que no exista otra biblioteca para esta carrera
      Optional<Biblioteca> existente = bibliotecaRepository
          .findByCarrera_IdCarreraAndTipoBiblioteca(request.getCarreraId(), TipoBiblioteca.CARRERA);

      if (existente.isPresent() && !existente.get().getId_biblioteca().equals(biblioteca.getId_biblioteca())) {
        throw new BusinessException("Ya existe una biblioteca de carrera para: " + carrera.getNombre_carrera());
      }

      biblioteca.setCarrera(carrera);
    } else {
      biblioteca.setCarrera(null); // opcional, si puede eliminar la relación
    }

    biblioteca.setNombre(request.getNombre());
    biblioteca.setTipoBiblioteca(request.getTipoBiblioteca());
    biblioteca.setDireccion(request.getDireccion());
    biblioteca.setTelefono(request.getTelefono());
    biblioteca.setEmail(request.getEmail());
    biblioteca.setHorario_atencion(request.getHorario_atencion());

    if (request.getEstado() != null) {
      biblioteca.setEstado(request.getEstado());
    }

    // Actualizar carrera
    if (request.getCarreraId() != null) {
      Carrera carrera = carreraRepository.findById(request.getCarreraId())
          .orElseThrow(() -> new ResourceNotFoundException("Carrera no encontrada"));
      biblioteca.setCarrera(carrera);
    }
    if (logoFile != null && !logoFile.isEmpty()) {
      // eliminar anterior
      storageService.eliminar(biblioteca.getLogoUrl(), TipoArchivo.LOGOS);

      // guardar nuevo
      String logoUrl = storageService.guardar(TipoArchivo.LOGOS, logoFile);
      biblioteca.setLogoUrl(logoUrl);
    }
    // Actualizar encargado
    asignarEncargados(biblioteca, request.getEncargadosIds());

    Biblioteca updated = bibliotecaRepository.save(biblioteca);
    BibliotecaResponse valoresNuevos = mapToResponse(biblioteca);
    auditoriaService.registrar(AuditoriaAcciones.ACTUALIZAR_BIBLIOTECA, AuditoriaTablas.BIBLIOTECAS,
        updated.getId_biblioteca(), valoresAnteriores, valoresNuevos, updated.getId_biblioteca());

    return valoresNuevos;
  }

  private void asignarEncargados(Biblioteca biblioteca, List<Long> encargadosIds) {

    if (encargadosIds == null || encargadosIds.isEmpty()) {
      return;
    }

    // ✅ Validar duplicados
    Set<Long> idsUnicos = new HashSet<>(encargadosIds);
    if (idsUnicos.size() != encargadosIds.size()) {
      throw new BusinessException("Existen IDs de encargados duplicados");
    }

    // ✅ Obtener usuarios
    List<Usuario> usuarios = usuarioRepository.findAllById(idsUnicos);
    if (usuarios.size() != idsUnicos.size()) {
      throw new ResourceNotFoundException("Uno o más encargados no existen");
    }

    // ✅ Limpiar encargados antiguos
    biblioteca.getEncargados().clear();

    boolean yaHayPrincipal = false;

    for (Usuario usuario : usuarios) {
      // Determinar rol del sistema
      boolean esBibliotecario = usuario.getRoles().stream()
          .anyMatch(r -> r.getName().equals("ROLE_BIBLIOTECARIO"));
      boolean esAuxiliar = usuario.getRoles().stream()
          .anyMatch(r -> r.getName().equals("ROLE_AUXILIAR"));

      if (!esBibliotecario && !esAuxiliar) {
        throw new BusinessException(
            "El usuario " + usuario.getUsername() + " no tiene rol válido para ser encargado");
      }

      RolEncargado rolEncargado;

      if (esBibliotecario) {
        if (yaHayPrincipal) {
          throw new BusinessException("Solo puede existir un encargado PRINCIPAL por biblioteca");
        }
        rolEncargado = RolEncargado.PRINCIPAL;
        yaHayPrincipal = true;
      } else {
        rolEncargado = RolEncargado.AUXILIAR;
      }

      BibliotecaEncargado be = new BibliotecaEncargado();
      be.setBiblioteca(biblioteca);
      be.setUsuario(usuario);
      be.setActivo(true);
      be.setRolEncargado(rolEncargado);
      be.setFechaAsignacion(LocalDateTime.now());

      biblioteca.getEncargados().add(be);
    }

    if (!yaHayPrincipal) {
      throw new BusinessException("Debe existir al menos un encargado PRINCIPAL");
    }
  }

  @Transactional
  public void delete(Long id) {
    Biblioteca biblioteca = bibliotecaRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada con id: " + id));

    // Validar que no tenga ejemplares
    Long ejemplaresCount = ejemplarRepository.countByBibliotecaAndEstado(id,
        null);
    if (ejemplaresCount != null && ejemplaresCount > 0) {
      throw new BusinessException(
          "No se puede eliminar la biblioteca porque tiene " + ejemplaresCount + " ejemplar(es) registrado(s)");
    }
    bibliotecaRepository.delete(biblioteca);
    String logoUrl = biblioteca.getLogoUrl();
    if (logoUrl != null && !logoUrl.isBlank()) {
      storageService.eliminar(logoUrl, TipoArchivo.LOGOS);
    }
    auditoriaService.registrar(AuditoriaAcciones.ELIMINAR_BIBLIOTECA, AuditoriaTablas.BIBLIOTECAS,
        biblioteca.getId_biblioteca(), biblioteca.getNombre(), null, biblioteca.getId_biblioteca());
  }

  @Transactional
  public void cambiarEstado(Long id, EstadoBiblioteca nuevoEstado) {
    Biblioteca biblioteca = bibliotecaRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada con id: " + id));

    EstadoBiblioteca estadoAnterior = biblioteca.getEstado();

    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();

    boolean esAdmin = userDetails.getAuthorities().stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));

    // Si NO es admin, debe ser el encargado
    if (!esAdmin) {
      // if (biblioteca.getEncargado() == null ||
      // !biblioteca.getEncargado().getId_usuario().equals(userDetails.getId())) {

      // throw new AccessDeniedException(
      // "No tiene permiso para cambiar el estado de esta biblioteca");
      // }
      boolean esEncargado = encargadoRepository
          .existsByBiblioteca_IdBibliotecaAndUsuario_IdUsuarioAndActivoTrue(
              biblioteca.getIdBiblioteca(), userDetails.getId());

      if (!esEncargado) {
        throw new AccessDeniedException("No tiene permiso para cambiar el estado de esta biblioteca");
      }
    }

    biblioteca.setEstado(nuevoEstado);

    bibliotecaRepository.save(biblioteca);

    auditoriaService.registrar(AuditoriaAcciones.CAMBIAR_ESTADO_BIBLIOTECA, AuditoriaTablas.BIBLIOTECAS,
        biblioteca.getId_biblioteca(), estadoAnterior, nuevoEstado, biblioteca.getId_biblioteca());
  }

  @Transactional
  public void asignarEncargado(Long bibliotecaId, List<Long> usuariosIds, MultipartFile respaldoFile,
      long usuarioActualId) {
    // System.out.println("asignarEncargadBIB");
    Biblioteca biblioteca = bibliotecaRepository.findById(bibliotecaId)
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada"));
    Usuario usuarioActual = usuarioRepository.findById(usuarioActualId)
        .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado"));

    boolean esAdmin = usuarioActual.getRoles().stream()
        .anyMatch(r -> r.getName().equals("ROLE_ADMIN"));

    boolean esBibliotecario = usuarioActual.getRoles().stream()
        .anyMatch(r -> r.getName().equals("ROLE_BIBLIOTECARIO"));

    if (!esAdmin && !esBibliotecario) {
      throw new BusinessException("No tienes permisos para asignar encargados");
    }
    // validar que el bibliotecario es el encargado de la bibilioteca a agregar
    if (esBibliotecario) {
      boolean yaAsignado = biblioteca.getEncargados().stream()
          .anyMatch(be -> be.getUsuario().getId_usuario().equals(usuarioActual.getId_usuario()) && be.getActivo());
      if (!yaAsignado) {
        throw new BusinessException("Solo puedes asignar auxiliares a la biblioteca a la que perteneces.");
      }
    }

    for (Long usuarioId : usuariosIds) {
      Usuario usuario = usuarioRepository.findById(usuarioId)
          .orElseThrow(() -> new ResourceNotFoundException(
              "Usuario no encontrado con id: " + usuarioId));
      if (!Boolean.TRUE.equals(usuario.isEnabled())) {
        throw new BusinessException(
            "El usuario " + usuario.getUsername()
                + " está inhabilitado y no puede ser asignado como encargado");
      }
      // Verificar rol válido
      boolean esBibliotecarioEst = usuario.getRoles().stream()
          .anyMatch(role -> role.getName().equals("ROLE_BIBLIOTECARIO") ||
              role.getName().equals("ROLE_ESTUDIANTE"));
      if (!esBibliotecarioEst) {
        throw new BusinessException(
            "El usuario " + usuario.getUsername() +
                " debe tener rol de BIBLIOTECARIO o ESTUDIANTE");
      }

      // Evitar duplicados activos
      boolean yaAsignado = biblioteca.getEncargados().stream()
          .anyMatch(be -> be.getUsuario().getId_usuario().equals(usuarioId) && be.getActivo());
      if (yaAsignado) {
        continue; // Si ya está activo, saltar al siguiente
      }
      if (encargadoRepository
          .existsByUsuario_IdUsuarioAndActivoTrue(usuarioId)) {
        throw new BusinessException(
            "El usuario " + usuario.getUsername()
                + " ya tiene una biblioteca asignada");
      }
      // Asignar rol automático
      RolEncargado rol = usuario.getRoles().stream()
          .anyMatch(r -> r.getName().equals("ROLE_BIBLIOTECARIO")) ? RolEncargado.PRINCIPAL : RolEncargado.AUXILIAR;

      boolean esEstudiante = usuario.getRoles().stream()
          .anyMatch(r -> r.getName().equals("ROLE_ESTUDIANTE"));

      if (esEstudiante) {
        Role rolAuxiliar = roleRepository.findByName("ROLE_AUXILIAR")
            .orElseThrow(() -> new ResourceNotFoundException("Rol AUXILIAR no encontrado"));

        // Evitar duplicar el rol
        boolean yaTieneAuxiliar = usuario.getRoles().stream()
            .anyMatch(r -> r.getName().equals("ROLE_AUXILIAR"));

        if (!yaTieneAuxiliar) {
          usuario.getRoles().add(rolAuxiliar);
          usuarioRepository.save(usuario); // importante persistir cambio
        }
      }

      BibliotecaEncargado be = new BibliotecaEncargado();
      be.setBiblioteca(biblioteca);
      be.setUsuario(usuario);
      be.setActivo(true);
      be.setRolEncargado(rol);
      be.setFechaAsignacion(LocalDateTime.now());
      if (respaldoFile != null && !respaldoFile.isEmpty()) {

        String respaldoUrl = storageService.guardar(
            TipoArchivo.RESPALDOS_ENCARGADOS,
            respaldoFile);

        be.setRespaldoUrl(respaldoUrl);
      }
      biblioteca.getEncargados().add(be);
      auditoriaService.registrar(AuditoriaAcciones.ASIGNAR_ENCARGADO_BIBLIOTECA, AuditoriaTablas.BIBLIOTECA_ENCARGADOS,
          biblioteca.getId_biblioteca(), null, "Encargado: " +
              be.getUsuario().getUsername(),
          biblioteca.getId_biblioteca());
    }
    bibliotecaRepository.save(biblioteca);
  }

  @Transactional
  public String uploadEncargadoImagen(
      Long bibliotecaId,
      Long usuarioId,
      MultipartFile imagen, long usuarioActualId) {

    Biblioteca biblioteca = bibliotecaRepository.findById(bibliotecaId)
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada"));

    BibliotecaEncargado encargado = biblioteca.getEncargados()
        .stream()
        .filter(be -> be.getUsuario().getId_usuario().equals(usuarioId)
            && be.getActivo())
        .findFirst()
        .orElseThrow(() -> new ResourceNotFoundException("Encargado no encontrado"));

    Usuario usuarioActual = usuarioRepository.findById(usuarioActualId)
        .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado"));
    boolean esBibliotecario = usuarioActual.getRoles().stream()
        .anyMatch(r -> r.getName().equals("ROLE_BIBLIOTECARIO"));

    // validar que el bibliotecario es el encargado de la bibilioteca a agregar
    if (esBibliotecario) {
      boolean yaAsignado = biblioteca.getEncargados().stream()
          .anyMatch(be -> be.getUsuario().getId_usuario().equals(usuarioActual.getId_usuario()) && be.getActivo());
      if (!yaAsignado) {
        throw new BusinessException(
            "Solo puedes actualizar respaldo de auxiliares a la biblioteca a la que perteneces.");
      }
    }
    if (imagen == null || imagen.isEmpty()) {
      throw new BusinessException("La imagen es requerida");
    }
    String respaldoAnterior = encargado.getRespaldoUrl();
    storageService.eliminar(respaldoAnterior, TipoArchivo.RESPALDOS_ENCARGADOS);
    String imagenUrl = storageService.guardar(
        TipoArchivo.RESPALDOS_ENCARGADOS,
        imagen);

    encargado.setRespaldoUrl(imagenUrl);

    encargadoRepository.save(encargado);
    auditoriaService.registrar(
        AuditoriaAcciones.ACTUALIZAR_RESPALDO_ENCARGADO,
        AuditoriaTablas.BIBLIOTECA_ENCARGADOS,
        bibliotecaId,
        respaldoAnterior,
        imagenUrl, biblioteca.getId_biblioteca());
    return imagenUrl;
  }

  @Transactional(readOnly = true)
  public List<BibliotecaResponse> findAll() {
    return bibliotecaRepository.findAll().stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true)
  public List<BibliotecaResponse> findActivas() {
    return bibliotecaRepository.findByEstadoOrdered(EstadoBiblioteca.ACTIVA).stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true)
  public BibliotecaResponse findById(Long id) {
    Biblioteca biblioteca = bibliotecaRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada con id: " + id));
    return mapToResponse(biblioteca);
  }

  @Transactional(readOnly = true)
  public List<BibliotecaResponse> findByTipo(TipoBiblioteca tipo) {
    return bibliotecaRepository.findByTipoBiblioteca(tipo).stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true)
  public BibliotecaResponse findBibliotecaFacultativa() {
    Biblioteca biblioteca = bibliotecaRepository.findBibliotecaFacultativa()
        .orElseThrow(() -> new ResourceNotFoundException("No existe biblioteca facultativa"));
    return mapToResponse(biblioteca);
  }

  @Transactional(readOnly = true)
  public List<BibliotecaResponse> findByCarrera(Long carreraId) {
    return bibliotecaRepository.findByCarrera_IdCarrera(carreraId).stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true)
  public List<BibliotecaResponse> search(String searchTerm) {
    return bibliotecaRepository.searchBibliotecas(searchTerm).stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true)
  public EstadisticasBibliotecaResponse obtenerEstadisticas(Long id) {
    Biblioteca biblioteca = bibliotecaRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no encontrada con id: " + id));

    EstadisticasBibliotecaResponse stats = new EstadisticasBibliotecaResponse();

    BibliotecaSimpleResponse biblioResp = new BibliotecaSimpleResponse();
    biblioResp.setId_biblioteca(biblioteca.getId_biblioteca());
    biblioResp.setNombre(biblioteca.getNombre());
    biblioResp.setTipoBiblioteca(biblioteca.getTipoBiblioteca());
    stats.setBiblioteca(biblioResp);

    // Obtener ejemplares
    List<Ejemplar> ejemplares = ejemplarRepository.findByBiblioteca_IdBiblioteca(id);
    stats.setTotalEjemplares(ejemplares.size());

    long disponibles = ejemplares.stream()
        .filter(e -> e.getEstadoEjemplar() == EstadoEjemplar.DISPONIBLE)
        .count();
    stats.setEjemplaresDisponibles((int) disponibles);

    long prestados = ejemplares.stream()
        .filter(e -> e.getEstadoEjemplar() == EstadoEjemplar.PRESTADO)
        .count();
    stats.setEjemplaresPrestados((int) prestados);

    // Contar libros únicos
    long librosUnicos = ejemplares.stream()
        .map(e -> e.getEdicion().getLibro().getIdLibro())
        // .map(e -> e.getLibro().getId_libro())
        .distinct()
        .count();
    stats.setTotalLibros((int) librosUnicos);

    // // Préstamos activos
    // List<Prestamo> prestamosActivos = prestamoRepository
    // .findByBiblioteca_IdBibliotecaAndEstadoPrestamo(id, EstadoPrestamo.ACTIVO);
    // stats.setPrestamosActivos(prestamosActivos.size());

    // // Préstamos vencidos
    // List<Prestamo> vencidos =
    // prestamoRepository.findPrestamosVencidos(LocalDate.now())
    // .stream()
    // .filter(p -> p.getBiblioteca().getId_biblioteca().equals(id))
    // .collect(Collectors.toList());
    // stats.setPrestamosVencidos(vencidos.size());

    // // Reservas pendientes
    // List<Reserva> reservas = reservaRepository
    // .findByBiblioteca_IdBibliotecaAndEstadoReserva(id, EstadoReserva.PENDIENTE);
    // stats.setReservasPendientes(reservas != null ? reservas.size() : 0);

    // // Usuarios activos (usuarios con préstamos en esta biblioteca)
    // Long usuariosActivos =
    // prestamoRepository.countUsuariosActivosByBiblioteca(id);
    // stats.setUsuariosActivos(usuariosActivos != null ? usuariosActivos.intValue()
    // : 0);

    // // Libros más prestados
    // List<Object[]> librosMasPrestados = prestamoRepository
    // .findLibrosMasPrestadosByBiblioteca(id);

    // List<LibroMasPrestadoResponse> topLibros = librosMasPrestados.stream()
    // .limit(10)
    // .map(arr -> {
    // LibroMasPrestadoResponse libro = new LibroMasPrestadoResponse();
    // libro.setTitulo((String) arr[0]);
    // libro.setCantidadPrestamos((Long) arr[1]);
    // return libro;
    // })
    // .collect(Collectors.toList());
    // stats.setLibrosMasPrestados(topLibros);

    return stats;
  }

  // @Transactional(readOnly = true)
  // public InventarioBibliotecaResponse obtenerInventario(Long id) {
  // Biblioteca biblioteca = bibliotecaRepository.findById(id)
  // .orElseThrow(() -> new ResourceNotFoundException("Biblioteca no
  // encontrada"));

  // InventarioBibliotecaResponse inventario = new InventarioBibliotecaResponse();
  // inventario.setBiblioteca(mapToSimpleResponse(biblioteca));

  // // Contar ejemplares por estado
  // Long disponibles = ejemplarRepository.countByBibliotecaAndEstado(id,
  // EstadoEjemplar.DISPONIBLE);
  // Long prestados = ejemplarRepository.countByBibliotecaAndEstado(id,
  // EstadoEjemplar.PRESTADO);
  // Long reservados = ejemplarRepository.countByBibliotecaAndEstado(id,
  // EstadoEjemplar.RESERVADO);
  // Long enReparacion = ejemplarRepository.countByBibliotecaAndEstado(id,
  // EstadoEjemplar.EN_REPARACION);
  // Long baja = ejemplarRepository.countByBibliotecaAndEstado(id,
  // EstadoEjemplar.BAJA);
  // Long perdidos = ejemplarRepository.countByBibliotecaAndEstado(id,
  // EstadoEjemplar.PERDIDO);

  // inventario.setDisponibles(disponibles != null ? disponibles.intValue() : 0);
  // inventario.setPrestados(prestados != null ? prestados.intValue() : 0);
  // inventario.setReservados(reservados != null ? reservados.intValue() : 0);
  // inventario.setEnReparacion(enReparacion != null ? enReparacion.intValue() :
  // 0);
  // inventario.setBaja(baja != null ? baja.intValue() : 0);
  // inventario.setPerdidos(perdidos != null ? perdidos.intValue() : 0);
  // inventario.setTotal(
  // inventario.getDisponibles() + inventario.getPrestados() +
  // inventario.getReservados() + inventario.getEnReparacion() +
  // inventario.getBaja() + inventario.getPerdidos()
  // );

  // return inventario;
  // }

  private BibliotecaResponse mapToResponse(Biblioteca biblioteca) {
    BibliotecaResponse response = new BibliotecaResponse();
    response.setId_biblioteca(biblioteca.getId_biblioteca());
    response.setNombre(biblioteca.getNombre());
    response.setTipoBiblioteca(biblioteca.getTipoBiblioteca());
    response.setDireccion(biblioteca.getDireccion());
    response.setTelefono(biblioteca.getTelefono());
    response.setEmail(biblioteca.getEmail());
    response.setHorario_atencion(biblioteca.getHorario_atencion());
    response.setEstado(biblioteca.getEstado());
    response.setLogoUrl(biblioteca.getLogoUrl());

    // Carrera
    if (biblioteca.getCarrera() != null) {
      CarreraSimpleResponse carrera = new CarreraSimpleResponse();
      carrera.setId_carrera(biblioteca.getCarrera().getId_carrera());
      carrera.setNombre_carrera(biblioteca.getCarrera().getNombre_carrera());
      carrera.setCodigo_carrera(biblioteca.getCarrera().getCodigo_carrera());
      response.setCarrera(carrera);
    }

    // Encargado
    // if (biblioteca.getEncargado() != null) {
    // UsuarioSimpleResponse encargado = new UsuarioSimpleResponse();
    // encargado.setId_usuario(biblioteca.getEncargado().getId_usuario());
    // encargado.setUsername(biblioteca.getEncargado().getUsername());
    // encargado.setNombreCompleto(
    // biblioteca.getEncargado().getPersona().getNombre() + " " +
    // biblioteca.getEncargado().getPersona().getApellido_pat());
    // response.setEncargado(encargado);
    // }

    List<BibliotecaEncargado> encargadosActivos = encargadoRepository
        .findEncargadosActivosConDetalle(biblioteca.getIdBiblioteca());

    List<EncargadoSimpleResponse> encargados = encargadosActivos.stream()
        .map(be -> {
          EncargadoSimpleResponse e = new EncargadoSimpleResponse();
          e.setIdUsuario(be.getUsuario().getId_usuario());
          e.setUsername(be.getUsuario().getUsername());
          var p = be.getUsuario().getPersona();
          e.setNombreCompleto(p.getNombre() + " " + p.getApellido_pat() + " " + p.getApellido_mat());
          e.setRol(be.getRolEncargado().name());
          e.setRespaldoUrl(be.getRespaldoUrl());
          return e;
        })
        .collect(Collectors.toList());

    response.setEncargados(encargados);

    // Calcular estadísticas básicas
    Long total = ejemplarRepository.countByBiblioteca_IdBiblioteca(biblioteca.getId_biblioteca());
    response.setEjemplaresTotal(total != null ? total.intValue() : 0);

    Long disponibles = ejemplarRepository.countByBibliotecaAndEstado(
        biblioteca.getId_biblioteca(), EstadoEjemplar.DISPONIBLE);
    response.setEjemplaresDisponibles(disponibles != null ? disponibles.intValue() : 0);

    return response;
  }

  // private BibliotecaSimpleResponse mapToSimpleResponse(Biblioteca biblioteca) {
  // BibliotecaSimpleResponse response = new BibliotecaSimpleResponse();
  // response.setId_biblioteca(biblioteca.getId_biblioteca());
  // response.setNombre(biblioteca.getNombre());
  // response.setTipoBiblioteca(biblioteca.getTipoBiblioteca());
  // return response;
  // }
}

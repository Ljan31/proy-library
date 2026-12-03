package com.proyecto.fhce.library.services.library;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.proyecto.fhce.library.constant.AuditoriaAcciones;
import com.proyecto.fhce.library.constant.AuditoriaTablas;
import com.proyecto.fhce.library.dto.request.library.BusquedaLibroRequest;
import com.proyecto.fhce.library.dto.request.library.LibroLoteRequest.AutorItem;
import com.proyecto.fhce.library.dto.request.library.LibroRequest;
import com.proyecto.fhce.library.dto.response.PageResponse;
import com.proyecto.fhce.library.dto.response.library.AutorResponse;
import com.proyecto.fhce.library.dto.response.library.CategoriaLibroResponse;
import com.proyecto.fhce.library.dto.response.library.EdicionResponse;
import com.proyecto.fhce.library.dto.response.library.LibroResponse;
import com.proyecto.fhce.library.entities.Autor;
import com.proyecto.fhce.library.entities.CategoriaLibro;
import com.proyecto.fhce.library.entities.Edicion;
import com.proyecto.fhce.library.entities.Ejemplar;
import com.proyecto.fhce.library.entities.Libro;
import com.proyecto.fhce.library.enums.EstadoEjemplar;
import com.proyecto.fhce.library.exception.BusinessException;
import com.proyecto.fhce.library.exception.ResourceNotFoundException;
import com.proyecto.fhce.library.repositories.AutorRepository;
import com.proyecto.fhce.library.repositories.CategoriaLibroRepository;
import com.proyecto.fhce.library.repositories.EdicionRepository;
import com.proyecto.fhce.library.repositories.EjemplarRepository;
import com.proyecto.fhce.library.repositories.HistorialEstadoEjemplarRepository;
import com.proyecto.fhce.library.repositories.LibroRepository;
import com.proyecto.fhce.library.repositories.PrestamoRepository;
import com.proyecto.fhce.library.repositories.ReservaRepository;
import com.proyecto.fhce.library.services.AuditoriaService;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;

@Service
public class LibroServiceImpl implements LibroService {
  private final LibroRepository libroRepository;
  private final CategoriaLibroRepository categoriaRepository;
  private final EjemplarRepository ejemplarRepository;
  private final EdicionRepository edicionRepository;
  private final AutorRepository autorRepository;
  private final PrestamoRepository prestamoRepository;
  private final HistorialEstadoEjemplarRepository historialEstadoEjemplarRepository;
  private final ReservaRepository reservaRepository;
  private final AuditoriaService auditoriaService;

  public LibroServiceImpl(LibroRepository libroRepository, CategoriaLibroRepository categoriaRepository,
      EjemplarRepository ejemplarRepository, EdicionRepository edicionRepository, AutorRepository autorRepository,
      PrestamoRepository prestamoRepository, HistorialEstadoEjemplarRepository historialEstadoEjemplarRepository,
      ReservaRepository reservaRepository, AuditoriaService auditoriaService) {
    this.libroRepository = libroRepository;
    this.categoriaRepository = categoriaRepository;
    this.ejemplarRepository = ejemplarRepository;
    this.edicionRepository = edicionRepository;
    this.autorRepository = autorRepository;
    this.prestamoRepository = prestamoRepository;
    this.historialEstadoEjemplarRepository = historialEstadoEjemplarRepository;
    this.reservaRepository = reservaRepository;
    this.auditoriaService = auditoriaService;
  }

  @Transactional
  public LibroResponse create(LibroRequest request) {
    Libro libro = new Libro();
    libro.setTitulo(request.getTitulo());
    libro.setIdioma(request.getIdioma());
    libro.setDescripcion(request.getDescripcion());

    asignarCategoria(libro, request.getCategoriaId());
    asignarAutores(libro, request.getAutorIds(), request.getAutores());

    Libro guardado = libroRepository.save(libro);
    Long bibliotecaId = null;

    if (guardado.getEdiciones() != null && !guardado.getEdiciones().isEmpty()
        && guardado.getEdiciones().get(0).getEjemplares() != null
        && !guardado.getEdiciones().get(0).getEjemplares().isEmpty()
        && guardado.getEdiciones().get(0).getEjemplares().get(0).getBiblioteca() != null) {

      bibliotecaId = guardado.getEdiciones().get(0)
          .getEjemplares().get(0)
          .getBiblioteca().getIdBiblioteca();
    }
    auditoriaService.registrar(
        AuditoriaAcciones.CREAR_LIBRO,
        AuditoriaTablas.LIBROS,
        guardado.getIdLibro(),
        null,
        mapToAuditoria(guardado),
        bibliotecaId);

    return mapToResponse(guardado);
  }

  @Transactional
  public LibroResponse update(Long id, LibroRequest request) {
    Libro libro = libroRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Libro no encontrado con id: " + id));
    Map<String, Object> anterior = mapToAuditoria(libro);

    libro.setTitulo(request.getTitulo());
    libro.setIdioma(request.getIdioma());
    libro.setDescripcion(request.getDescripcion());

    asignarCategoria(libro, request.getCategoriaId());
    asignarAutores(
        libro,
        request.getAutorIds(),
        request.getAutores());

    Libro actualizado = libroRepository.save(libro);
    Long bibliotecaId = null;

    if (actualizado.getEdiciones() != null && !actualizado.getEdiciones().isEmpty()
        && actualizado.getEdiciones().get(0).getEjemplares() != null
        && !actualizado.getEdiciones().get(0).getEjemplares().isEmpty()
        && actualizado.getEdiciones().get(0).getEjemplares().get(0).getBiblioteca() != null) {

      bibliotecaId = actualizado.getEdiciones().get(0)
          .getEjemplares().get(0)
          .getBiblioteca().getIdBiblioteca();
    }
    auditoriaService.registrar(
        AuditoriaAcciones.ACTUALIZAR_LIBRO,
        AuditoriaTablas.LIBROS,
        actualizado.getIdLibro(),
        anterior,
        mapToAuditoria(actualizado),
        bibliotecaId);

    return mapToResponse(actualizado);
  }

  @Transactional(readOnly = true)
  public LibroResponse findById(Long id) {
    // Libro libro = libroRepository.findByIdWithAutores(id)
    Libro libro = libroRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Libro no encontrado con id: " + id));
    return mapToResponse(libro);
  }

  @Transactional(readOnly = true)
  public List<LibroResponse> findAll() {
    return libroRepository.findAll().stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true)
  public List<LibroResponse> search(String searchTerm, Long bibliotecaId) {
    return libroRepository.searchLibros(searchTerm, bibliotecaId).stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  @Transactional(readOnly = true) // *
  public PageResponse<LibroResponse> busquedaAvanzada(BusquedaLibroRequest request, Pageable pageable) {
    // Aquí implementarías una búsqueda con Specification o Criteria API
    // Por simplicidad, usamos búsqueda básica
    // List<Libro> libros = libroRepository.findAll();
    Specification<Libro> spec = Specification.where(null);
    // Aplicar filtros
    if (request.getBusqueda() != null && !request.getBusqueda().isBlank()) {

      String[] palabras = request.getBusqueda()
          .trim()
          .toLowerCase()
          .split("\\s+");

      spec = spec.and((root, query, cb) -> {

        query.distinct(true);

        Join<Libro, Autor> autorJoin = root.join("autores", JoinType.LEFT);

        List<Predicate> condiciones = new ArrayList<>();

        for (String palabra : palabras) {

          String texto = "%" + palabra + "%";

          condiciones.add(
              cb.or(
                  cb.like(cb.lower(root.get("titulo")), texto),
                  cb.like(cb.lower(autorJoin.get("nombre")), texto)));
        }

        return cb.and(condiciones.toArray(new Predicate[0]));
      });
    }

    // if (request.getTitulo() != null || request.getAutor() != null) {
    // spec = spec.and((root, query, cb) -> {

    // query.distinct(true);

    // List<Predicate> predicates = new ArrayList<>();

    // if (request.getTitulo() != null) {
    // predicates.add(
    // cb.like(
    // cb.lower(root.get("titulo")),
    // "%" + request.getTitulo().toLowerCase() + "%"));
    // }

    // if (request.getAutor() != null) {
    // predicates.add(
    // cb.like(
    // cb.lower(root.join("autores", JoinType.LEFT).get("nombre")),
    // "%" + request.getAutor().toLowerCase() + "%"));
    // }

    // return cb.or(predicates.toArray(new Predicate[0]));
    // });
    // }

    if (request.getCategoriaId() != null) {
      spec = spec.and((root, query, cb) -> cb.equal(root.get("categoria").get("idCategoria"),
          request.getCategoriaId()));
    }

    if (request.getAnoPublicacion() != null) {
      spec = spec.and((root, query, cb) -> {
        query.distinct(true);
        return cb.equal(
            root.join("ediciones").get("anoPublicacion"),
            request.getAnoPublicacion());
      });
    }
    // if (request.getAutor() != null) {
    // spec = spec.and((root, query, cb) -> {
    // query.distinct(true);
    // return cb.like(
    // cb.lower(root.join("autores").get("nombre")),
    // "%" + request.getAutor().toLowerCase() + "%");
    // });
    // }
    // ResultadoBusquedaLibroResponse response = new
    // ResultadoBusquedaLibroResponse();
    // response.setLibros(libros.stream().map(this::mapToResponse).collect(Collectors.toList()));
    // response.setTotalResultados(libros.size());
    // Page<Libro> page = libroRepository.findAll(spec, pageable);

    // ResultadoBusquedaLibroResponse response = new
    // ResultadoBusquedaLibroResponse();
    // response.setLibros(
    // page.getContent().stream()
    // .map(this::mapToResponse)
    // .collect(Collectors.toList())
    // );
    // response.setTotalResultados(page.getTotalElements());
    Page<LibroResponse> page = libroRepository.findAll(spec, pageable).map(this::mapToResponse);
    return new PageResponse<>(page);
  }

  @Transactional
  public void delete(Long id) {
    Libro libro = libroRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Libro no encontrada con id: " + id));

    if (prestamoRepository.existsByEjemplarEdicionLibroIdLibro(id)) {
      throw new BusinessException(
          "No se puede eliminar el libro porque tiene préstamos asociados.");
    }

    if (historialEstadoEjemplarRepository
        .existsByEjemplarEdicionLibroIdLibro(id)) {

      throw new BusinessException(
          "No se puede eliminar el libro porque tiene historial de estados asociado.");
    }

    if (reservaRepository.existsByEjemplarEdicionLibroIdLibro(id)) {
      throw new BusinessException(
          "No se puede eliminar el libro porque tiene reservas asociadas.");
    }

    Map<String, Object> anterior = mapToAuditoria(libro);
    Long bibliotecaId = null;

    if (libro.getEdiciones() != null && !libro.getEdiciones().isEmpty()
        && libro.getEdiciones().get(0).getEjemplares() != null
        && !libro.getEdiciones().get(0).getEjemplares().isEmpty()
        && libro.getEdiciones().get(0).getEjemplares().get(0).getBiblioteca() != null) {

      bibliotecaId = libro.getEdiciones().get(0)
          .getEjemplares().get(0)
          .getBiblioteca().getIdBiblioteca();
    }
    libroRepository.delete(libro);

    auditoriaService.registrar(
        AuditoriaAcciones.ELIMINAR_LIBRO,
        AuditoriaTablas.LIBROS,
        id,
        anterior,
        null,
        bibliotecaId);

  }

  private LibroResponse mapToResponse(Libro libro) {
    LibroResponse response = new LibroResponse();
    response.setIdLibro(libro.getIdLibro());
    response.setTitulo(libro.getTitulo());
    response.setIdioma(libro.getIdioma());
    response.setDescripcion(libro.getDescripcion());

    // Categoría
    if (libro.getCategoria() != null) {
      response.setCategoria(mapCategoriaToResponse(libro.getCategoria()));
    }

    if (libro.getAutores() != null) {
      response.setAutores(mapAutoresToResponse(libro.getAutores()));
    }
    // ✅ Ediciones del libro
    List<Edicion> ediciones = edicionRepository.findByLibro_IdLibro(libro.getIdLibro());
    response.setEdiciones(ediciones.stream().map(ed -> {
      EdicionResponse er = new EdicionResponse();
      er.setIdEdicion(ed.getIdEdicion());
      er.setEditorial(ed.getEditorial());
      er.setAnoPublicacion(ed.getAnoPublicacion());
      er.setEdicion(ed.getEdicion());
      er.setIsbn(ed.getIsbn());
      er.setImagenPortada(ed.getImagenPortada());
      er.setPdfUrl(ed.getPdfUrl());
      return er;
    }).collect(Collectors.toList()));

    // ✅ Totales agregados de todos los ejemplares del libro (via ediciones)
    List<Ejemplar> todosEjemplares = ejemplarRepository.findByLibroId(libro.getIdLibro());
    response.setEjemplaresTotal(todosEjemplares.size());
    response.setEjemplaresDisponibles(
        (int) todosEjemplares.stream()
            .filter(e -> e.getEstadoEjemplar() == EstadoEjemplar.DISPONIBLE)
            .count());

    if (!todosEjemplares.isEmpty()) {
      response.setIdBiblioteca(
          todosEjemplares.get(0).getBiblioteca().getIdBiblioteca());
      response.setNombreBiblioteca(todosEjemplares.get(0).getBiblioteca().getNombre());
    }
    return response;
  }

  private CategoriaLibroResponse mapCategoriaToResponse(CategoriaLibro categoria) {
    CategoriaLibroResponse response = new CategoriaLibroResponse();
    response.setId_categoria(categoria.getId_categoria());
    response.setNombre_categoria(categoria.getNombre_categoria());
    response.setDescripcion(categoria.getDescripcion());
    response.setCodigo_dewey(categoria.getCodigo_dewey());
    return response;
  }

  private List<AutorResponse> mapAutoresToResponse(List<Autor> autores) {
    if (autores == null) {
      return null;
    }

    return autores.stream().map(a -> {
      AutorResponse ar = new AutorResponse();
      ar.setIdAutor(a.getIdAutor());
      ar.setNombre(a.getNombre());
      return ar;
    }).collect(Collectors.toList());
  }

  private void asignarCategoria(Libro libro, Long categoriaId) {
    if (categoriaId != null) {
      CategoriaLibro categoria = categoriaRepository.findById(categoriaId)
          .orElseThrow(() -> new ResourceNotFoundException("Categoría no encontrada con id: " + categoriaId));
      libro.setCategoria(categoria);
    } else {
      libro.setCategoria(null);
    }
  }

  private void asignarAutores(
      Libro libro,
      List<Long> autorIds,
      List<AutorItem> autoresNuevos) {
    List<Autor> autoresFinales = new ArrayList<>();

    // 1. Agregar autores existentes
    if (autorIds != null && !autorIds.isEmpty()) {
      autoresFinales.addAll(autorRepository.findAllById(autorIds));
    }

    // 2. Agregar autores nuevos
    if (autoresNuevos != null && !autoresNuevos.isEmpty()) {
      for (AutorItem item : autoresNuevos) {

        if (item.getNombre() == null || item.getNombre().isBlank()) {
          continue;
        }

        Autor autor = autorRepository
            .findByNombreIgnoreCase(item.getNombre().trim())
            .orElseGet(() -> {
              Autor nuevo = new Autor();
              nuevo.setNombre(item.getNombre().trim());
              return autorRepository.save(nuevo);
            });

        autoresFinales.add(autor);
      }
    }

    // 3. Asignar todos los autores juntos
    libro.setAutores(autoresFinales);
  }

  private Map<String, Object> mapToAuditoria(Libro libro) {
    Map<String, Object> datos = new LinkedHashMap<>();

    datos.put("idLibro", libro.getIdLibro());
    datos.put("titulo", libro.getTitulo());
    datos.put("idioma", libro.getIdioma());
    datos.put("descripcion", libro.getDescripcion());

    datos.put("categoria", libro.getCategoria() != null
        ? libro.getCategoria().getNombre_categoria()
        : null);

    datos.put("autores", libro.getAutores() == null
        ? List.of()
        : libro.getAutores().stream()
            .map(Autor::getNombre)
            .collect(Collectors.toList()));

    return datos;
  }
}

package com.proyecto.fhce.library.services.library;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.proyecto.fhce.library.constant.AuditoriaAcciones;
import com.proyecto.fhce.library.constant.AuditoriaTablas;
import com.proyecto.fhce.library.dto.request.library.EdicionRequest;
import com.proyecto.fhce.library.dto.response.library.EdicionResponse;
import com.proyecto.fhce.library.dto.response.library.LibroSimpleResponse;
import com.proyecto.fhce.library.entities.Autor;
import com.proyecto.fhce.library.entities.Edicion;
import com.proyecto.fhce.library.entities.Ejemplar;
import com.proyecto.fhce.library.entities.Libro;
import com.proyecto.fhce.library.enums.EstadoEjemplar;
import com.proyecto.fhce.library.enums.TipoArchivo;
import com.proyecto.fhce.library.exception.BusinessException;
import com.proyecto.fhce.library.exception.DuplicateResourceException;
import com.proyecto.fhce.library.exception.ResourceNotFoundException;
import com.proyecto.fhce.library.repositories.EdicionRepository;
import com.proyecto.fhce.library.repositories.EjemplarRepository;
import com.proyecto.fhce.library.repositories.LibroRepository;
import com.proyecto.fhce.library.services.AuditoriaService;

@Service
@Transactional
public class EdicionServiceImpl implements EdicionService {

  private final EdicionRepository edicionRepository;
  private final LibroRepository libroRepository;
  private final EjemplarRepository ejemplarRepository;
  private final StorageService storageService;
  private final AuditoriaService auditoriaService;

  public EdicionServiceImpl(EdicionRepository edicionRepository, LibroRepository libroRepository,
      EjemplarRepository ejemplarRepository, StorageService storageService, AuditoriaService auditoriaService) {
    this.edicionRepository = edicionRepository;
    this.libroRepository = libroRepository;
    this.ejemplarRepository = ejemplarRepository;
    this.storageService = storageService;
    this.auditoriaService = auditoriaService;
  }

  public EdicionResponse create(EdicionRequest request, MultipartFile portadaFile, MultipartFile pdfFile) {
    // ── Validar ISBN ──────────────────────────────────────
    Edicion edicion = new Edicion();
    if (request.getIsbn() != null && !request.getIsbn().isBlank()) {

      String isbn = request.getIsbn().trim();

      if (edicionRepository.existsByIsbn(isbn)) {
        throw new DuplicateResourceException(
            "Ya existe una edición registrada con el ISBN: " + isbn);
      }

      edicion.setIsbn(isbn);

    } else {
      edicion.setIsbn(null);
    }

    Libro libro = libroRepository.findById(request.getLibroId())
        .orElseThrow(() -> new ResourceNotFoundException("Libro no encontrado con id: " + request.getLibroId()));

    edicion.setEditorial(request.getEditorial());
    edicion.setAnoPublicacion(request.getAnoPublicacion());
    edicion.setEdicion(request.getEdicion());
    edicion.setLibro(libro);
    if (portadaFile != null && !portadaFile.isEmpty()) {
      edicion.setImagenPortada(storageService.guardar(TipoArchivo.PORTADAS, portadaFile));
    } else if (request.getImagenPortada() != null) {
      edicion.setImagenPortada(request.getImagenPortada());
    }
    if (pdfFile != null && !pdfFile.isEmpty()) {
      edicion.setPdfUrl(storageService.guardar(TipoArchivo.PDFS, pdfFile));
    } else if (request.getPdfUrl() != null) {
      edicion.setPdfUrl(request.getPdfUrl());
    }
    Edicion guardada = edicionRepository.save(edicion);
    EdicionResponse valoresNuevos = mapToResponse(guardada);
    Long bibliotecaId = null;

    if (libro.getEdiciones() != null && !libro.getEdiciones().isEmpty()
        && libro.getEdiciones().get(0).getEjemplares() != null
        && !libro.getEdiciones().get(0).getEjemplares().isEmpty()
        && libro.getEdiciones().get(0).getEjemplares().get(0).getBiblioteca() != null) {

      bibliotecaId = libro.getEdiciones().get(0)
          .getEjemplares().get(0)
          .getBiblioteca().getIdBiblioteca();
    }
    auditoriaService.registrar(
        AuditoriaAcciones.CREAR_EDICION,
        AuditoriaTablas.EDICIONES,
        guardada.getIdEdicion(),
        null,
        valoresNuevos, bibliotecaId);

    return valoresNuevos;
  }

  public EdicionResponse update(Long id, EdicionRequest request, MultipartFile portadaFile, MultipartFile pdfFile) {
    Edicion edicion = edicionRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Edición no encontrada con id: " + id));

    EdicionResponse valoresAnteriores = mapToResponse(edicion);
    if (request.getIsbn() != null && !request.getIsbn().isBlank()) {

      String isbn = request.getIsbn().trim();

      if (edicionRepository.existsByIsbnAndIdEdicionNot(
          isbn, id)) {

        throw new DuplicateResourceException(
            "Ya existe otra edición con ISBN: " + isbn);
      }

      edicion.setIsbn(isbn);
    } else {
      edicion.setIsbn(null);
    }
    edicion.setEditorial(request.getEditorial());
    edicion.setAnoPublicacion(request.getAnoPublicacion());
    edicion.setEdicion(request.getEdicion());

    if (portadaFile != null && !portadaFile.isEmpty()) {
      storageService.eliminar(edicion.getImagenPortada(), TipoArchivo.PORTADAS);
      edicion.setImagenPortada(storageService.guardar(TipoArchivo.PORTADAS, portadaFile));

    } else if (request.getImagenPortada() != null) {
      storageService.eliminar(edicion.getImagenPortada(), TipoArchivo.PORTADAS);
      edicion.setImagenPortada(request.getImagenPortada());
    }

    if (pdfFile != null && !pdfFile.isEmpty()) {
      storageService.eliminar(edicion.getPdfUrl(), TipoArchivo.PDFS);
      edicion.setPdfUrl(storageService.guardar(TipoArchivo.PDFS, pdfFile));

    } else if (request.getPdfUrl() != null) {
      storageService.eliminar(edicion.getPdfUrl(), TipoArchivo.PDFS);
      edicion.setPdfUrl(request.getPdfUrl());
    }
    Edicion actualizada = edicionRepository.save(edicion);

    EdicionResponse valoresNuevos = mapToResponse(actualizada);

    auditoriaService.registrar(
        AuditoriaAcciones.ACTUALIZAR_EDICION,
        AuditoriaTablas.EDICIONES,
        actualizada.getIdEdicion(),
        valoresAnteriores,
        valoresNuevos,
        edicion.getEjemplares().get(0).getBiblioteca().getIdBiblioteca());

    return valoresNuevos;
  }

  @Transactional(readOnly = true)
  public EdicionResponse findById(Long id) {
    Edicion edicion = edicionRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Edición no encontrada con id: " + id));
    return mapToResponse(edicion);
  }

  @Transactional(readOnly = true)
  public List<EdicionResponse> findByLibro(Long libroId) {
    return edicionRepository.findByLibro_IdLibro(libroId).stream()
        .map(this::mapToResponse)
        .collect(Collectors.toList());
  }

  public void delete(Long id) {
    Edicion edicion = edicionRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Edición no encontrada con id: " + id));

    boolean tieneEjemplares = !ejemplarRepository.findByEdicion_IdEdicion(id).isEmpty();
    // Ver valor
    if (tieneEjemplares) {
      throw new BusinessException("No se puede eliminar una edición que tiene ejemplares registrados");
    }

    EdicionResponse valoresAnteriores = mapToResponse(edicion);
    // Eliminar portada
    if (edicion.getImagenPortada() != null &&
        !edicion.getImagenPortada().isBlank()) {

      storageService.eliminar(
          edicion.getImagenPortada(),
          TipoArchivo.PORTADAS);
    }

    // Eliminar PDF
    if (edicion.getPdfUrl() != null &&
        !edicion.getPdfUrl().isBlank()) {

      storageService.eliminar(
          edicion.getPdfUrl(),
          TipoArchivo.PDFS);
    }
    Long idBib = null;

    if (edicion.getEjemplares() != null && !edicion.getEjemplares().isEmpty()) {
      idBib = edicion.getEjemplares()
          .get(0)
          .getBiblioteca()
          .getIdBiblioteca();
    }
    edicionRepository.delete(edicion);
    auditoriaService.registrar(
        AuditoriaAcciones.ELIMINAR_EDICION,
        AuditoriaTablas.EDICIONES,
        edicion.getIdEdicion(),
        valoresAnteriores,
        null, idBib);
  }

  private EdicionResponse mapToResponse(Edicion edicion) {
    EdicionResponse response = new EdicionResponse();
    response.setIdEdicion(edicion.getIdEdicion());
    response.setEditorial(edicion.getEditorial());
    response.setAnoPublicacion(edicion.getAnoPublicacion());
    response.setEdicion(edicion.getEdicion());
    response.setIsbn(edicion.getIsbn());
    response.setImagenPortada(edicion.getImagenPortada());
    response.setPdfUrl(edicion.getPdfUrl());

    if (edicion.getLibro() != null) {
      LibroSimpleResponse libro = new LibroSimpleResponse();
      libro.setIdLibro(edicion.getLibro().getIdLibro());
      libro.setTitulo(edicion.getLibro().getTitulo());
      libro.setAutores(mapAutoresToString(edicion.getLibro().getAutores()));
      response.setLibro(libro);
    }

    // Conteo de ejemplares de esta edición
    List<Ejemplar> ejemplares = ejemplarRepository.findByEdicion_IdEdicion(edicion.getIdEdicion());
    response.setEjemplaresTotal(ejemplares.size());
    response.setEjemplaresDisponibles(
        (int) ejemplares.stream()
            .filter(e -> e.getEstadoEjemplar() == EstadoEjemplar.DISPONIBLE)
            .count());

    return response;
  }

  private String mapAutoresToString(List<Autor> autores) {
    if (autores == null || autores.isEmpty()) {
      return "";
    }

    return autores.stream()
        .map(Autor::getNombre)
        .collect(Collectors.joining(", "));
  }
}
package com.proyecto.fhce.library.repositories;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.proyecto.fhce.library.entities.Edicion;

public interface EdicionRepository extends JpaRepository<Edicion, Long> {

  List<Edicion> findByLibro_IdLibro(Long libroId);

  List<Edicion> findByEditorialContainingIgnoreCase(String editorial);

  @Query("SELECT e FROM Edicion e WHERE e.libro.idLibro = :libroId " +
      "ORDER BY e.anoPublicacion DESC")
  List<Edicion> findByLibroOrderByAnoDesc(@Param("libroId") Long libroId);

  boolean existsByIsbn(String isbn);

  boolean existsByIsbnAndIdEdicionNot(String isbn, Long idEdicion);
}
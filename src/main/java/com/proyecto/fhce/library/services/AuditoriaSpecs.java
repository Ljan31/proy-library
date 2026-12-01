package com.proyecto.fhce.library.services;

import java.util.ArrayList;
import java.util.List;

import org.springframework.data.jpa.domain.Specification;

import com.proyecto.fhce.library.dto.AuditoriaFiltro;
import com.proyecto.fhce.library.entities.Auditoria;

import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;

public final class AuditoriaSpecs {
  private AuditoriaSpecs() {
  }

  public static Specification<Auditoria> de(AuditoriaFiltro f) {
    return (root, query, cb) -> {
      // JOIN FETCH solo en la consulta de datos, nunca en el COUNT
      if (query.getResultType() != Long.class && query.getResultType() != long.class) {
        root.fetch("usuario", JoinType.LEFT).fetch("persona", JoinType.LEFT);
      }
      List<Predicate> p = new ArrayList<>();
      if (f.usuarioId() != null)
        p.add(cb.equal(root.get("usuario").get("idUsuario"), f.usuarioId()));
      if (f.tabla() != null)
        p.add(cb.equal(root.get("tablaAfectada"), f.tabla()));
      if (f.idRegistro() != null)
        p.add(cb.equal(root.get("id_registro"), f.idRegistro()));
      if (f.accion() != null)
        p.add(cb.equal(root.get("accion"), f.accion()));
      if (f.bibliotecaId() != null)
        p.add(cb.equal(root.get("biblioteca").get("idBiblioteca"), f.bibliotecaId()));
      if (f.actorTipo() != null)
        p.add(cb.equal(root.get("actorTipo"), f.actorTipo()));
      if (f.desde() != null)
        p.add(cb.greaterThanOrEqualTo(root.get("fechaHora"), f.desde()));
      if (f.hasta() != null)
        p.add(cb.lessThanOrEqualTo(root.get("fechaHora"), f.hasta()));
      return cb.and(p.toArray(Predicate[]::new));
    };
  }
}
package com.proyecto.fhce.library.dto;

import java.time.LocalDateTime;

import com.proyecto.fhce.library.enums.ActorTipo;

public record AuditoriaFiltro(Long usuarioId, String tabla, Long idRegistro,
    String accion, Long bibliotecaId, ActorTipo actorTipo,
    LocalDateTime desde, LocalDateTime hasta) {
}
package com.proyecto.fhce.library.dto.response;

import java.time.LocalDateTime;

public record AuditoriaBibliotecaResponse(
    Long idAuditoria, String accion, String tablaAfectada, Long idRegistro,
    String actor, LocalDateTime fechaHora, String valoresAnteriores, String valoresNuevos) {
}
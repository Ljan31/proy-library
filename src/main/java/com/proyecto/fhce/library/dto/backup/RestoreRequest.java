package com.proyecto.fhce.library.dto.backup;

import jakarta.validation.constraints.NotBlank;

/**
 * Confirmación explícita: debe ser igual al código del backup a restaurar.
 * El cliente NO puede indicar nombres de base de datos ni rutas: el destino lo
 * decide el servidor.
 */
public record RestoreRequest(@NotBlank(message = "La confirmación es obligatoria") String confirmation) {
}

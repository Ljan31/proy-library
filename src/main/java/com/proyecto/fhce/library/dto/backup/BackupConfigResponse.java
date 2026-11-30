package com.proyecto.fhce.library.dto.backup;

import java.util.List;

/**
 * Solo configuración no sensible: sin rutas absolutas, credenciales ni
 * secretos.
 */
public record BackupConfigResponse(boolean enabled, String storage, boolean schedulerEnabled, String cron,
        String zone, int maxBackups, int minVerifiedBackups, int maxAgeDays, int maxConcurrentJobs,
        long timeoutSeconds, List<String> backedUpDirectories) {
}

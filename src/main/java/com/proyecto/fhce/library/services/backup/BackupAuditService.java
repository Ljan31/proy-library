package com.proyecto.fhce.library.services.backup;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;

import com.proyecto.fhce.library.services.AuditoriaService;

/**
 * Fachada de auditoría. Siempre deja traza en log; escribe en la tabla
 * audit_logs (AuditoriaService existente)
 * solo cuando hay una petición HTTP, porque esa clase obtiene IP y usuario del
 * request. Los resultados de los
 * trabajos asíncronos quedan en backup_operations (que incluye usuario, fechas
 * y resultado).
 * Nunca registra JWT, contraseñas ni contenido de archivos.
 */
@Service
public class BackupAuditService {
  private static final Logger log = LoggerFactory.getLogger("backup.audit");

  private final AuditoriaService auditoria;

  public BackupAuditService(AuditoriaService auditoria) {
    this.auditoria = auditoria;
  }

  public void event(String action, Long backupId, Map<String, Object> details) {
    log.info("action={} backupId={} user={} details={}", action, backupId, currentUser(), details);
    if (RequestContextHolder.getRequestAttributes() != null) {
      try {
        auditoria.registrar(action, "backups", backupId, null, details, null);
      } catch (RuntimeException e) {
        log.warn("No se pudo escribir en audit_logs para {}", action);
      }
    }
  }

  public static String currentUser() {
    Authentication a = SecurityContextHolder.getContext().getAuthentication();
    return (a == null || !a.isAuthenticated() || "anonymousUser".equals(a.getName())) ? "system" : a.getName();
  }
}

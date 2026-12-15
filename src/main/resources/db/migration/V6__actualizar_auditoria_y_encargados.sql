
-- ============================================
-- ACTUALIZACIÓN DE TABLA AUDIT_LOGS
-- ============================================

-- Agregar columnas para identificar al actor
ALTER TABLE audit_logs
ADD COLUMN actor_tipo VARCHAR(20);

ALTER TABLE audit_logs
ADD COLUMN actor_referencia VARCHAR(100);

-- Actualizar registros existentes
UPDATE audit_logs
SET actor_tipo = CASE
    WHEN usuario_id IS NOT NULL THEN 'USUARIO'
    ELSE 'SISTEMA'
END;

-- Establecer actor_tipo como obligatorio
ALTER TABLE audit_logs
ALTER COLUMN actor_tipo SET NOT NULL;

-- Agregar relación con biblioteca
ALTER TABLE audit_logs
ADD COLUMN biblioteca_id BIGINT;

ALTER TABLE audit_logs
ADD CONSTRAINT fk_audit_biblioteca
FOREIGN KEY (biblioteca_id)
REFERENCES bibliotecas(id_biblioteca);

-- Índices para auditoría
CREATE INDEX idx_audit_fecha
ON audit_logs (fecha_hora DESC);

CREATE INDEX idx_audit_tabla_registro
ON audit_logs (tabla_afectada, id_registro);

CREATE INDEX idx_audit_usuario_fecha
ON audit_logs (usuario_id, fecha_hora DESC);

CREATE INDEX idx_audit_biblioteca_fecha
ON audit_logs (biblioteca_id, fecha_hora DESC);


-- ============================================
-- ACTUALIZACIÓN DE BIBLIOTECA_ENCARGADOS
-- ============================================

-- Un encargado solo puede tener una asignación activa
CREATE UNIQUE INDEX uq_encargado_activo
ON biblioteca_encargados (usuario_id)
WHERE activo = true;

package com.proyecto.fhce.library.dto.backup;

import java.util.List;

public record BackupHealthResponse(String status, String pgClient, String pgServer, boolean storageWritable,
        long usableBytes, long activeOperations, List<String> missingDirectories, List<String> problems) {
}

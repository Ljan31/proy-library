package com.proyecto.fhce.library.core;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Contenido de manifest.json. Sin secretos ni rutas absolutas. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BackupManifest(
    int formatVersion,
    String backupId,
    String startedAt,
    String finishedAt,
    String status,
    List<String> components,
    List<Artifact> artifacts,
    List<FileEntry> files,
    List<String> sourceLabels,
    Database database,
    Map<String, String> versions,
    Consistency consistency,
    List<String> warnings) {

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Artifact(String name, long size, String sha256) {
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record FileEntry(String path, long size, String sha256) {
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Database(String name, int tableCount, int tocEntries) {
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Consistency(String strategy, String databaseCapturedAt, String filesCaptureStartedAt,
      String filesCaptureFinishedAt, int filesNewerThanDatabaseSnapshot) {
  }
}

package com.proyecto.fhce.library.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * Configuración centralizada del módulo (prefijo app.backup, definida en
 * application.properties).
 */
@Component
@Validated
@ConfigurationProperties(prefix = "app.backup")
public class BackupProperties {

  private boolean enabled = true;
  @Valid
  private final Storage storage = new Storage();
  private final Files files = new Files();
  private final Scheduler scheduler = new Scheduler();
  @Valid
  private final Retention retention = new Retention();
  @Valid
  private final Execution execution = new Execution();
  private final Postgres postgres = new Postgres();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public Storage getStorage() {
    return storage;
  }

  public Files getFiles() {
    return files;
  }

  public Scheduler getScheduler() {
    return scheduler;
  }

  public Retention getRetention() {
    return retention;
  }

  public Execution getExecution() {
    return execution;
  }

  public Postgres getPostgres() {
    return postgres;
  }

  public static class Storage {
    @Valid
    private final Local local = new Local();

    public Local getLocal() {
      return local;
    }

    public static class Local {
      private boolean enabled = true;
      @NotBlank
      private String directory = "./backups";

      public boolean isEnabled() {
        return enabled;
      }

      public void setEnabled(boolean enabled) {
        this.enabled = enabled;
      }

      public String getDirectory() {
        return directory;
      }

      public void setDirectory(String directory) {
        this.directory = directory;
      }
    }
  }

  public static class Files {
    /**
     * Directorios adicionales con formato etiqueta=ruta. Los de StorageProperties
     * se incluyen automáticamente.
     */
    private List<String> directories = new ArrayList<>();

    public List<String> getDirectories() {
      return directories;
    }

    public void setDirectories(List<String> directories) {
      this.directories = directories;
    }
  }

  public static class Scheduler {
    private boolean enabled = false;
    private String cron = "0 0 4 * * *";
    private String zone = "UTC";

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public String getCron() {
      return cron;
    }

    public void setCron(String cron) {
      this.cron = cron;
    }

    public String getZone() {
      return zone;
    }

    public void setZone(String zone) {
      this.zone = zone;
    }
  }

  public static class Retention {
    @Min(1)
    private int maxBackups = 30;
    @Min(1)
    private int minVerifiedBackups = 2;
    @Min(1)
    private int maxAgeDays = 90;

    public int getMaxBackups() {
      return maxBackups;
    }

    public void setMaxBackups(int v) {
      this.maxBackups = v;
    }

    public int getMinVerifiedBackups() {
      return minVerifiedBackups;
    }

    public void setMinVerifiedBackups(int v) {
      this.minVerifiedBackups = v;
    }

    public int getMaxAgeDays() {
      return maxAgeDays;
    }

    public void setMaxAgeDays(int v) {
      this.maxAgeDays = v;
    }
  }

  public static class Execution {
    private Duration timeout = Duration.ofHours(1);
    @Min(1)
    private int maxConcurrentJobs = 1;

    public Duration getTimeout() {
      return timeout;
    }

    public void setTimeout(Duration timeout) {
      this.timeout = timeout;
    }

    public int getMaxConcurrentJobs() {
      return maxConcurrentJobs;
    }

    public void setMaxConcurrentJobs(int v) {
      this.maxConcurrentJobs = v;
    }
  }

  public static class Postgres {
    /** Directorio de pg_dump/pg_restore/psql. Vacío = usar el PATH. */
    private String binDir = "";

    public String getBinDir() {
      return binDir;
    }

    public void setBinDir(String binDir) {
      this.binDir = binDir;
    }
  }
}

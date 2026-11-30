package com.proyecto.fhce.library.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class BackupExecutorConfig {

  /**
   * Pool dedicado: los trabajos de backup no compiten con el pool de @Scheduled
   * ni con el de Tomcat.
   */
  @Bean(name = "backupExecutor", destroyMethod = "shutdown")
  ExecutorService backupExecutor(BackupProperties props) {
    AtomicInteger n = new AtomicInteger();
    return Executors.newFixedThreadPool(props.getExecution().getMaxConcurrentJobs(), r -> {
      Thread t = new Thread(r, "backup-job-" + n.incrementAndGet());
      t.setDaemon(false);
      return t;
    });
  }
}

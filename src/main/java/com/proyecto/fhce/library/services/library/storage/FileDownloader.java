package com.proyecto.fhce.library.services.library.storage;

import java.io.IOException;

/** Descarga el contenido de una URL remota ya guardada en la base de datos. */
public interface FileDownloader {

  byte[] download(String url) throws IOException;
}

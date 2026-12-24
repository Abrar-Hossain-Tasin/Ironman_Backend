package com.ironman.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/** A folder of this computer. For a server only if the folder outlives a new version, and is in the backup. */
@Service
@ConditionalOnProperty(name = "app.photos.store", havingValue = "folder", matchIfMissing = true)
public class FolderPhotoStore implements PhotoStore {
  private final Path folder;

  public FolderPhotoStore(@Value("${app.photos.folder}") String folder) {
    this.folder = Path.of(folder).toAbsolutePath().normalize();
  }

  @Override
  public void save(String path, byte[] jpeg) {
    try {
      Files.createDirectories(file(path).getParent());
      Files.write(file(path), jpeg);
    } catch (IOException ex) {
      throw new UncheckedIOException("The photo could not be saved", ex);
    }
  }

  @Override
  public byte[] load(String path) {
    try {
      return Files.readAllBytes(file(path));
    } catch (IOException ex) {
      throw new UncheckedIOException("The photo could not be read", ex);
    }
  }

  private Path file(String path) {
    Path file = folder.resolve(path).normalize();
    if (!file.startsWith(folder)) {
      throw new IllegalArgumentException("Outside the folder of the photos");
    }
    return file;
  }
}

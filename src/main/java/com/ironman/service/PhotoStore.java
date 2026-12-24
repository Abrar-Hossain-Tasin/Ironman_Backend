package com.ironman.service;

/** Where the files of the photos lie. Nobody but the backend can open it. */
public interface PhotoStore {
  /** @param path for example "orders/…/….jpg" */
  void save(String path, byte[] jpeg);

  byte[] load(String path);
}

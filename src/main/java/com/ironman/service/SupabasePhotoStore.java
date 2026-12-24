package com.ironman.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

/** A private bucket of Supabase. The key never leaves the backend, and the bucket must not be public. */
@Service
@ConditionalOnProperty(name = "app.photos.store", havingValue = "supabase")
public class SupabasePhotoStore implements PhotoStore {
  private final RestTemplate http;
  private final String bucketUrl;
  private final String key;

  public SupabasePhotoStore(RestTemplate http, @Value("${app.photos.supabase.url}") String url, @Value("${app.photos.supabase.bucket}") String bucket,
                            @Value("${app.photos.supabase.key}") String key) {
    this.http = http;
    this.bucketUrl = url + "/storage/v1/object/" + bucket + "/";
    this.key = key;
  }

  @Override
  public void save(String path, byte[] jpeg) {
    HttpHeaders headers = headers();
    headers.setContentType(MediaType.IMAGE_JPEG);
    http.exchange(bucketUrl + path, HttpMethod.POST, new HttpEntity<>(jpeg, headers), Void.class);
  }

  @Override
  public byte[] load(String path) {
    return http.exchange(bucketUrl + path, HttpMethod.GET, new HttpEntity<>(headers()), byte[].class).getBody();
  }

  private HttpHeaders headers() {
    var headers = new HttpHeaders();
    headers.setBearerAuth(key);
    headers.set("apikey", key);
    return headers;
  }
}

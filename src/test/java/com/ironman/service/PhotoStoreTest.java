package com.ironman.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ironman.config.ProductionEnvironmentValidator;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.HashMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestTemplate;

/** Both places for photos. Nothing here leaves this computer. */
class PhotoStoreTest {
  private static final byte[] PICTURE = {1, 2, 3};

  @Test
  void aFolderKeepsThemAndNothingOutsideOfIt(@TempDir Path folder) {
    var store = new FolderPhotoStore(folder.toString());
    store.save("orders/a/b.jpg", PICTURE);
    assertThat(store.load("orders/a/b.jpg")).isEqualTo(PICTURE);
    assertThatThrownBy(() -> store.load("../secret.txt")).isInstanceOf(IllegalArgumentException.class);
  }

  /** The key goes only to the store itself. */
  @Test
  void aPrivateBucketGetsThemWithTheKey() throws Exception {
    var files = new HashMap<String, byte[]>();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/storage/v1/object/", exchange -> {
      boolean isAllowed = "Bearer test-only-key".equals(exchange.getRequestHeaders().getFirst("Authorization"));
      String file = exchange.getRequestURI().getPath();
      byte[] answer = {};
      if (isAllowed && exchange.getRequestMethod().equals("POST")) {
        files.put(file, exchange.getRequestBody().readAllBytes());
      } else if (isAllowed) {
        answer = files.get(file);
      }
      exchange.sendResponseHeaders(isAllowed ? 200 : 400, answer.length == 0 ? -1 : answer.length);
      exchange.getResponseBody().write(answer);
      exchange.close();
    });
    server.start();
    try {
      String url = "http://127.0.0.1:" + server.getAddress().getPort();
      var store = new SupabasePhotoStore(new RestTemplate(), url, "clothes", "test-only-key");
      store.save("orders/a/b.jpg", PICTURE);
      assertThat(files).containsOnlyKeys("/storage/v1/object/clothes/orders/a/b.jpg");
      assertThat(store.load("orders/a/b.jpg")).isEqualTo(PICTURE);
      assertThatThrownBy(() -> new SupabasePhotoStore(new RestTemplate(), url, "clothes", "wrong").save("orders/a/c.jpg", PICTURE)).isInstanceOf(RuntimeException.class);
    } finally {
      server.stop(0);
    }
  }

  /** Most servers forget their own disk with every new version, and the photos are the shop's proof. */
  @Test
  void aLiveSystemKeepsPhotosWhereTheyLast() {
    var settings = new MockEnvironment().withProperty("STRICT_ENV_VALIDATION", "true").withProperty("app.photos.store", "folder").withProperty("app.photos.folder", "photos");
    assertThatThrownBy(() -> ProductionEnvironmentValidator.validate(settings)).hasMessageContaining("PHOTO_STORE must be supabase");
    settings.setProperty("app.photos.store", "supabase");
    assertThatThrownBy(() -> ProductionEnvironmentValidator.validate(settings)).hasMessageContaining("SUPABASE_SERVICE_KEY").hasMessageNotContaining("PHOTO_STORE must be supabase");
  }
}

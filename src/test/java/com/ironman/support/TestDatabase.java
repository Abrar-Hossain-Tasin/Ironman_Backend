package com.ironman.support;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.boot.SpringApplication;

/**
 * An empty database for one test run, on this computer only.
 *
 * <p>Normally it starts a small PostgreSQL server of its own in {@code target/test-database}, with
 * the PostgreSQL programs that are installed, and stops it at the end. Set {@code TEST_DATABASE_URL}
 * to use another empty test server instead. A server on another computer is refused, so that the
 * tests can never reach the real database.
 */
public final class TestDatabase {
  /** The two logins of database-setup.sql. The owner is no superuser, as on Supabase. */
  public static final String OWNER = "ironman_owner";
  public static final String BACKEND = "ironman_backend";
  public static final String PASSWORD = "test-only-password";
  private static final String NAME = "ironman_test";
  private static String server;

  private TestDatabase() {}

  /** Makes the database new and empty, with its logins but without tables, and gives its address. */
  public static synchronized String empty() {
    if (server == null) {
      String given = System.getenv("TEST_DATABASE_URL");
      server = given == null || given.isBlank() ? startOwnServer() : onlyThisComputer(given);
    }
    execute("drop database if exists " + NAME + " with (force)");
    execute("do $$ begin if not exists (select 1 from pg_roles where rolname = '" + OWNER + "') then create role "
        + OWNER + " login createrole; end if; end $$");
    execute("alter role " + OWNER + " password '" + PASSWORD + "'");
    execute(setup().replace("replace-me", PASSWORD));
    execute("create database " + NAME + " owner " + OWNER);
    return server.replaceFirst("(//[^/]+/).*", "$1" + NAME);
  }

  /** Changes the test data in a way that the backend's own login may not. */
  public static void asAdministrator(String sql) {
    try (Connection connection = DriverManager.getConnection(server.replaceFirst("(//[^/]+/)[^?]*", "$1" + NAME)); var statement = connection.createStatement()) {
      statement.execute(sql);
    } catch (SQLException ex) {
      throw new IllegalStateException("The test database refused: " + ex.getMessage(), ex);
    }
  }

  /** As the administrator of the test server. */
  private static void execute(String sql) {
    try (Connection connection = DriverManager.getConnection(server); var statement = connection.createStatement()) {
      statement.execute(sql);
    } catch (SQLException ex) {
      throw new IllegalStateException("The test database refused: " + ex.getMessage(), ex);
    }
  }

  private static String setup() {
    try {
      return Files.readString(Path.of("database-setup.sql"));
    } catch (IOException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static String onlyThisComputer(String url) {
    String host = URI.create(url.replaceFirst("^jdbc:", "")).getHost();
    if (!List.of("localhost", "127.0.0.1").contains(String.valueOf(host))) {
      throw new IllegalStateException("TEST_DATABASE_URL must point to a test server on this computer");
    }
    return url;
  }

  private static String startOwnServer() {
    Path programs = programs();
    Path home = Path.of("target", "test-database").toAbsolutePath();
    try {
      Files.createDirectories(home.getParent());
      if (!Files.exists(home.resolve("PG_VERSION"))) {
        run(programs, "initdb", "-D", home.toString(), "-U", "postgres", "-A", "trust", "-E", "UTF8",
            "--locale=C", "--no-sync");
      }
      if (Files.exists(home.resolve("postmaster.pid"))) {
        stop(programs, home); // left behind by a run that was cut off
      }
      int port = freePort();
      String options = "-p " + port + " -c listen_addresses=127.0.0.1 -c fsync=off -c synchronous_commit=off"
          + (windows() ? "" : " -k " + home);
      run(programs, "pg_ctl", "-D", home.toString(), "-l", home + ".log", "-o", options, "-w", "start");
      // After the backend has stopped. Otherwise it would wait 30 seconds for a database that is gone.
      SpringApplication.getShutdownHandlers().add(() -> stop(programs, home));
      return "jdbc:postgresql://127.0.0.1:" + port + "/postgres?user=postgres";
    } catch (IOException ex) {
      throw new IllegalStateException("The test database did not start", ex);
    }
  }

  private static void stop(Path programs, Path home) {
    try {
      run(programs, "pg_ctl", "-D", home.toString(), "-m", "fast", "-w", "stop");
    } catch (RuntimeException ignored) {
      // It was not running any more.
    }
  }

  private static Path programs() {
    var places = new ArrayList<Path>();
    if (System.getenv("PGBIN") != null) {
      places.add(Path.of(System.getenv("PGBIN")));
    }
    for (String version : List.of("17", "18", "16")) {
      places.add(Path.of("C:\\Program Files\\PostgreSQL\\" + version + "\\bin"));
      places.add(Path.of("/usr/lib/postgresql/" + version + "/bin"));
      places.add(Path.of("/opt/homebrew/opt/postgresql@" + version + "/bin"));
    }
    return places.stream().filter(place -> Files.exists(place.resolve(program("initdb")))).findFirst()
        .orElseThrow(() -> new IllegalStateException(
            "No PostgreSQL programs found. Install PostgreSQL 17, or set TEST_DATABASE_URL to an empty test server."));
  }

  private static void run(Path programs, String name, String... arguments) {
    Path output = Path.of("target", "test-database-" + name + ".log").toAbsolutePath();
    try {
      var command = Stream.concat(Stream.of(programs.resolve(program(name)).toString()), Stream.of(arguments)).toList();
      // To a file, not to us: the server would keep our pipe open and we would wait for ever.
      var process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
      if (process.waitFor() != 0) {
        throw new IllegalStateException(name + " failed: " + Files.readString(output));
      }
    } catch (IOException ex) {
      throw new IllegalStateException(name + " could not run", ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(name + " was interrupted", ex);
    }
  }

  private static int freePort() throws IOException {
    try (var socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }

  private static String program(String name) {
    return windows() ? name + ".exe" : name;
  }

  private static boolean windows() {
    return System.getProperty("os.name").startsWith("Windows");
  }
}

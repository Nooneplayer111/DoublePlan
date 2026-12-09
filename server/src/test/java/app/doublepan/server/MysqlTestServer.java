package app.doublepan.server;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.testcontainers.containers.MySQLContainer;

/**
 * Starts MySQL on this machine for tests. Docker uses Testcontainers. Otherwise a local mysqld
 * process is bound to 127.0.0.1. Tests never open a remote database.
 */
final class MysqlTestServer implements AutoCloseable {

    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final Runnable shutdown;
    private boolean closed;

    private MysqlTestServer(String jdbcUrl, String username, String password, Runnable shutdown) {
        this.jdbcUrl = jdbcUrl;
        this.username = username;
        this.password = password;
        this.shutdown = shutdown;
    }

    static boolean isAvailable() {
        return dockerWorks() || locateMysqld() != null;
    }

    static final String SKIP_MESSAGE =
            "跳过需要本机 MySQL 的集成测试：没有找到 mysqld，也没有 Docker。装有 mysqld 的 Linux 或 CI 会运行这些测试。只打包请用 mvn -DskipTests package。";

    static MysqlTestServer start() {
        if (!isAvailable()) {
            throw new IllegalStateException(SKIP_MESSAGE);
        }
        MysqlTestServer server = dockerWorks() ? startContainer() : startProcess();
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "doublepan-mysql-stop"));
        return server;
    }

    String jdbcUrl() {
        return jdbcUrl;
    }

    String username() {
        return username;
    }

    String password() {
        return password;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        shutdown.run();
    }

    private static boolean dockerWorks() {
        try {
            Process process = new ProcessBuilder("docker", "info")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            boolean finished = process.waitFor(3, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (Exception exception) {
            return false;
        }
    }

    @SuppressWarnings("resource")
    private static MysqlTestServer startContainer() {
        MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
                .withDatabaseName("doublepan")
                .withUsername("doublepan")
                .withPassword(UUID.randomUUID().toString().replace("-", ""));
        mysql.start();
        return new MysqlTestServer(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword(), mysql::stop);
    }

    private static MysqlTestServer startProcess() {
        Path mysqld = findMysqld();
        Path work;
        try {
            work = Files.createTempDirectory("doublepan-mysql-");
        } catch (IOException exception) {
            throw new IllegalStateException("Could not create a MySQL data directory.", exception);
        }
        Path data = work.resolve("data");
        Path initLog = work.resolve("init.err");
        Path runLog = work.resolve("run.err");
        Path socket = work.resolve("mysql.sock");
        Path pidFile = work.resolve("mysql.pid");
        Path initSql = work.resolve("init.sql");
        String username = "doublepan";
        String password = UUID.randomUUID().toString().replace("-", "");
        int port = freePort();
        try {
            Files.createDirectories(data);
            Files.writeString(
                    initSql,
                    """
                    CREATE DATABASE IF NOT EXISTS doublepan CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
                    CREATE USER IF NOT EXISTS 'doublepan'@'127.0.0.1' IDENTIFIED BY '%s';
                    GRANT ALL PRIVILEGES ON doublepan.* TO 'doublepan'@'127.0.0.1';
                    FLUSH PRIVILEGES;
                    """
                            .formatted(password));
            runAndWait(
                    List.of(
                            mysqld.toString(),
                            "--no-defaults",
                            "--initialize-insecure",
                            "--datadir=" + data,
                            "--log-error=" + initLog),
                    Duration.ofSeconds(60),
                    initLog);
            Process server = new ProcessBuilder(
                            mysqld.toString(),
                            "--no-defaults",
                            "--datadir=" + data,
                            "--bind-address=127.0.0.1",
                            "--port=" + port,
                            "--mysqlx=0",
                            "--socket=" + socket,
                            "--pid-file=" + pidFile,
                            "--log-error=" + runLog,
                            "--init-file=" + initSql,
                            "--secure-file-priv=" + work,
                            "--character-set-server=utf8mb4",
                            "--collation-server=utf8mb4_unicode_ci",
                            "--default-time-zone=+00:00",
                            "--performance-schema=OFF",
                            "--innodb-buffer-pool-size=64M",
                            "--max-connections=20")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            String jdbcUrl = "jdbc:mysql://127.0.0.1:" + port
                    + "/doublepan?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8";
            waitUntilReady(server, runLog, jdbcUrl, username, password);
            return new MysqlTestServer(jdbcUrl, username, password, () -> stopProcess(server));
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Could not start local MySQL. " + readLog(runLog), exception);
        }
    }

    private static Path findMysqld() {
        Path found = locateMysqld();
        if (found == null) {
            throw new IllegalStateException(SKIP_MESSAGE);
        }
        return found;
    }

    private static Path locateMysqld() {
        String override = System.getenv("DOUBLEPAN_TEST_MYSQLD");
        if (override != null && !override.isBlank() && Files.isExecutable(Path.of(override))) {
            return Path.of(override);
        }
        Path packaged = Path.of("/usr/sbin/mysqld");
        if (Files.isExecutable(packaged)) {
            return packaged;
        }
        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }
        for (String directory : path.split(File.pathSeparator)) {
            if (directory.isBlank()) {
                continue;
            }
            for (String name : new String[] {"mysqld", "mysqld.exe"}) {
                Path candidate = Path.of(directory).resolve(name);
                if (Files.isExecutable(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not reserve a local port.", exception);
        }
    }

    private static void runAndWait(List<String> command, Duration timeout, Path log) throws Exception {
        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS) || process.exitValue() != 0) {
            process.destroyForcibly();
            throw new IllegalStateException("mysqld --initialize-insecure failed.\n" + readLog(log));
        }
    }

    private static void waitUntilReady(Process server, Path log, String jdbcUrl, String username, String password)
            throws Exception {
        Class.forName("com.mysql.cj.jdbc.Driver");
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        SQLException last = null;
        while (System.nanoTime() < deadline) {
            if (!server.isAlive()) {
                throw new IllegalStateException("mysqld exited early.\n" + readLog(log));
            }
            try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password)) {
                if (connection.isValid(2)) {
                    return;
                }
            } catch (SQLException exception) {
                last = exception;
                Thread.sleep(200);
            }
        }
        server.destroyForcibly();
        throw new IllegalStateException("Local MySQL did not accept connections. " + last + "\n" + readLog(log));
    }

    private static void stopProcess(Process process) {
        if (!process.isAlive()) {
            return;
        }
        process.destroy();
        try {
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private static String readLog(Path log) {
        try {
            if (Files.isRegularFile(log)) {
                String text = Files.readString(log);
                return text.length() > 4000 ? text.substring(text.length() - 4000) : text;
            }
        } catch (IOException exception) {
            return exception.toString();
        }
        return "";
    }
}

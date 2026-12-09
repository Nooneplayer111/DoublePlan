package app.doublepan.server.service;

import app.doublepan.server.web.PayloadTooLargeException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class FileStore {

    public static final long MAX_FILE_BYTES = StreamingMultipart.MAX_FILE_BYTES;
    public static final long MAX_DIRECTORY_BYTES = 1024L * 1024 * 1024;

    private final Path root;
    private final Object lock = new Object();

    public FileStore(@Value("${doublepan.files.dir:data/files}") String directory) {
        this.root = Path.of(directory).toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    public Stored save(InputStream input, String contentType) throws IOException {
        synchronized (lock) {
            Files.createDirectories(root);
            long used = directoryBytes();
            if (used >= MAX_DIRECTORY_BYTES) {
                throw new PayloadTooLargeException("Photo directory is full. The cap is 1GB.");
            }
            UUID id = UUID.randomUUID();
            Path path = resolve(id.toString());
            boolean committed = false;
            try (OutputStream output = Files.newOutputStream(path)) {
                StreamingMultipart.Upload upload = StreamingMultipart.read(input, contentType, output);
                if (used + upload.size() > MAX_DIRECTORY_BYTES) {
                    throw new PayloadTooLargeException("Photo directory is full. The cap is 1GB.");
                }
                committed = true;
                return new Stored(id, upload.fileName(), upload.mime(), upload.size(), id.toString(), upload.fields());
            } finally {
                if (!committed) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    public Path resolveStored(String relativeName) throws IOException {
        Path path = resolve(relativeName);
        if (!Files.isRegularFile(path)) {
            return null;
        }
        Path realRoot = root.toRealPath();
        Path realFile = path.toRealPath();
        if (!realFile.startsWith(realRoot)) {
            return null;
        }
        return realFile;
    }

    public void delete(String relativeName) throws IOException {
        synchronized (lock) {
            Path path = resolve(relativeName);
            Files.deleteIfExists(path);
        }
    }

    private Path resolve(String relativeName) {
        if (relativeName == null || !relativeName.matches("[0-9a-fA-F-]{36}")) {
            throw new IllegalArgumentException("stored name");
        }
        Path path = root.resolve(relativeName).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("stored name");
        }
        return path;
    }

    private long directoryBytes() throws IOException {
        if (!Files.isDirectory(root)) {
            return 0;
        }
        long[] total = new long[1];
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) {
                    total[0] += attrs.size();
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return total[0];
    }

    public record Stored(
            UUID id, String fileName, String mime, long size, String relativeName, java.util.Map<String, String> fields) {}
}

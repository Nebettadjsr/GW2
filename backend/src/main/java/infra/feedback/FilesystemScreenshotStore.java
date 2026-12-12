package infra.feedback;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Feedback screenshots on local disk, one file {@code <uuid>.<ext>} per image directly in the configured
 * root. A file name is only ever built from a UUID and a detected extension, never from a name the player
 * sent, and every path is proven to stay inside the root. A write goes to a temporary file first and is
 * then renamed, so a reader never sees a partial file.
 */
public final class FilesystemScreenshotStore {
    private static final Pattern EXTENSION = Pattern.compile("png|jpg|webp");
    private static final String TEMPORARY_SUFFIX = ".tmp";

    /** A file in the root, for the orphan check. */
    public record Entry(String name, Instant modified) {}

    private final Path root;

    public FilesystemScreenshotStore(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public void write(UUID id, String extension, byte[] bytes) throws IOException {
        Path destination = confined(id + "." + extension, extension);
        Path temporary = confined(id + "." + UUID.randomUUID() + TEMPORARY_SUFFIX, null);
        Files.createDirectories(root);
        try {
            Files.write(temporary, bytes);
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** The file's bytes, or {@code null} when it is missing or not a regular file. */
    public byte[] read(UUID id, String extension) throws IOException {
        Path file = confined(id + "." + extension, extension);
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ? Files.readAllBytes(file) : null;
    }

    public void delete(UUID id, String extension) throws IOException {
        Files.deleteIfExists(confined(id + "." + extension, extension));
    }

    /** Every regular file in the root; empty when the root does not exist yet. */
    public List<Entry> list() throws IOException {
        if (!Files.isDirectory(root)) return List.of();
        List<Entry> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(root)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                out.add(new Entry(file.getFileName().toString(), Files.getLastModifiedTime(file).toInstant()));
            }
        }
        return out;
    }

    /** Deletes a file found by {@link #list()}; the name must be a plain file name inside the root. */
    public void deleteByName(String name) throws IOException {
        Files.deleteIfExists(confined(name, null));
    }

    private Path confined(String name, String extension) {
        if (extension != null && !EXTENSION.matcher(extension).matches()) {
            throw new IllegalArgumentException("not an accepted screenshot extension");
        }
        Path file = root.resolve(name).normalize();
        if (!root.equals(file.getParent())) {
            throw new IllegalArgumentException("screenshot path resolved outside the configured root");
        }
        return file;
    }
}

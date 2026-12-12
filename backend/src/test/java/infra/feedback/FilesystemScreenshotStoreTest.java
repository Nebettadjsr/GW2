package infra.feedback;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FilesystemScreenshotStoreTest {
    @TempDir Path dir;

    @Test
    void writesReadsAndDeletesByUuidNameWithoutLeavingTemporaryFiles() throws Exception {
        var store = new FilesystemScreenshotStore(dir.resolve("feedback"));
        UUID id = UUID.randomUUID();
        store.write(id, "png", new byte[] {1, 2, 3});
        assertArrayEquals(new byte[] {1, 2, 3}, store.read(id, "png"));
        assertEquals(java.util.List.of(id + ".png"), store.list().stream().map(FilesystemScreenshotStore.Entry::name).toList());
        store.delete(id, "png");
        assertNull(store.read(id, "png"));
        store.delete(id, "png");
        assertEquals(0, store.list().size());
    }

    @Test
    void refusesAnythingThatCouldLeaveTheRoot() throws Exception {
        var store = new FilesystemScreenshotStore(dir);
        assertThrows(IllegalArgumentException.class, () -> store.write(UUID.randomUUID(), "../x", new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> store.write(UUID.randomUUID(), "html", new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> store.deleteByName("../outside.png"));
        Files.writeString(dir.getParent().resolve("outside.png"), "x");
        assertThrows(IllegalArgumentException.class, () -> store.deleteByName("../outside.png"));
    }
}

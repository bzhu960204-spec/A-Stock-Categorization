package com.stockcard.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Idea attachment bytes (D3) and editor images (D3b) live on disk under {@code app.files.dir}; the database only keeps
 * the relative path.
 *
 * <p>Files are write-once: an upload writes its file before the row is inserted, and a file is removed only after the
 * transaction that deleted its row has committed. Deletions and {@link DatabaseBackupService} share {@link #locked}, so
 * every row in a backup has its file in the same backup.
 */
@Component
public class AttachmentStorage {

    private static final Logger log = LoggerFactory.getLogger(AttachmentStorage.class);
    static final String IDEA_DIR = "idea-attachments";
    static final String IMAGE_DIR = "images";
    static final String TMP_SUFFIX = ".tmp";

    private final Path root;
    private final ReentrantLock lock = new ReentrantLock();

    @Autowired
    public AttachmentStorage(@Value("${app.files.dir:./data/files}") String root) {
        this(Paths.get(root));
    }

    AttachmentStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    /** Writes the bytes to a new file and returns its path relative to {@link #root()} (always with {@code /}). */
    public String store(long ideaId, byte[] data) {
        return write(IDEA_DIR + "/" + ideaId + "/" + UUID.randomUUID(), data);
    }

    /** Writes an editor image to a new file under {@value #IMAGE_DIR} and returns its relative path. */
    public String storeImage(byte[] data) {
        return write(IMAGE_DIR + "/" + UUID.randomUUID(), data);
    }

    private String write(String relative, byte[] data) {
        Path target = resolve(relative);
        Path tmp = target.resolveSibling(target.getFileName() + TMP_SUFFIX);
        try {
            Files.createDirectories(target.getParent());
            Files.write(tmp, data);
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
            return relative;
        } catch (IOException e) {
            deleteQuietly(tmp);
            throw new UncheckedIOException("Cannot write file " + target, e);
        }
    }

    /** Empty when the file is missing (e.g. data/files was not restored together with the database). */
    public Optional<byte[]> read(String relative) {
        try {
            return Optional.of(Files.readAllBytes(resolve(relative)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read file " + relative, e);
        }
    }

    /**
     * Deletes the files once the surrounding transaction commits (immediately when there is none), so a rolled-back
     * delete keeps them. Their idea directory is removed too once it is empty.
     */
    public void deleteAfterCommit(Collection<String> relatives) {
        if (relatives.isEmpty()) return;
        List<String> copy = List.copyOf(relatives);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    delete(copy);
                }
            });
        } else {
            delete(copy);
        }
    }

    /** Removes a file written by {@link #store} whose row could not be saved. */
    public void discard(String relative) {
        delete(List.of(relative));
    }

    /** Runs {@code action} while no file can be deleted (used to back up the database and the files consistently). */
    public <T> T locked(Supplier<T> action) {
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    private void delete(List<String> relatives) {
        locked(() -> {
            for (String relative : relatives) {
                Path file = resolve(relative);
                deleteQuietly(file);
                Path dir = file.getParent();
                if (!dir.equals(root)) {
                    try {
                        Files.deleteIfExists(dir);
                    } catch (DirectoryNotEmptyException ignored) {
                        // other attachments of the same idea remain
                    } catch (IOException e) {
                        log.warn("Could not remove empty attachment directory {}", dir, e);
                    }
                }
            }
            return null;
        });
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Could not delete attachment file {}; it is no longer referenced", file, e);
        }
    }

    private Path resolve(String relative) {
        Path p = root.resolve(relative).normalize();
        if (!p.startsWith(root) || p.equals(root)) {
            throw new IllegalArgumentException("Attachment path escapes the files directory: " + relative);
        }
        return p;
    }
}

package com.stockcard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stockcard.entity.Idea;
import com.stockcard.entity.IdeaAttachment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Attachment bytes live in app.files.dir (D3); runs without a test transaction so after-commit cleanup happens. */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({IdeaService.class, AttachmentStorage.class})
class IdeaAttachmentFilesTest {

    @TempDir
    static Path files;

    @DynamicPropertySource
    static void filesDir(DynamicPropertyRegistry registry) {
        registry.add("app.files.dir", files::toString);
    }

    @Autowired
    IdeaService ideaService;

    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.execute("DELETE FROM ideas");
    }

    @Test
    void uploadWritesAFileThatDownloadReadsBack() {
        Idea idea = ideaService.create("idea", null, null, 0, null);
        byte[] bytes = "研报内容".getBytes(StandardCharsets.UTF_8);

        IdeaAttachment saved = ideaService.saveAttachment(idea.getId(), "研报.txt", "text/plain", bytes.length, bytes);

        assertThat(saved.getStoragePath()).startsWith("idea-attachments/" + idea.getId() + "/");
        assertThat(files.resolve(saved.getStoragePath())).hasBinaryContent(bytes);
        IdeaAttachment loaded =
                ideaService.getAttachment(idea.getId(), saved.getId()).orElseThrow();
        assertThat(ideaService.readAttachment(loaded)).contains(bytes);
    }

    @Test
    void missingFileReadsAsEmpty() throws Exception {
        Idea idea = ideaService.create("idea", null, null, 0, null);
        IdeaAttachment saved = ideaService.saveAttachment(idea.getId(), "a.txt", "text/plain", 1, new byte[] {'a'});
        Files.delete(files.resolve(saved.getStoragePath()));

        assertThat(ideaService.readAttachment(saved)).isEmpty();
    }

    @Test
    void deletingAnAttachmentRemovesOnlyItsFile() {
        Idea idea = ideaService.create("idea", null, null, 0, null);
        IdeaAttachment gone = ideaService.saveAttachment(idea.getId(), "a.txt", "text/plain", 1, new byte[] {'a'});
        IdeaAttachment kept = ideaService.saveAttachment(idea.getId(), "b.txt", "text/plain", 1, new byte[] {'b'});

        assertThat(ideaService.deleteAttachment(idea.getId(), gone.getId())).isTrue();

        assertThat(files.resolve(gone.getStoragePath())).doesNotExist();
        assertThat(files.resolve(kept.getStoragePath())).exists();
    }

    @Test
    void deletingAnIdeaRemovesItsFilesAndDirectory() {
        Idea idea = ideaService.create("idea", null, null, 0, null);
        Idea other = ideaService.create("other", null, null, 0, null);
        IdeaAttachment a = ideaService.saveAttachment(idea.getId(), "a.txt", "text/plain", 1, new byte[] {'a'});
        ideaService.saveAttachment(idea.getId(), "b.txt", "text/plain", 1, new byte[] {'b'});
        IdeaAttachment kept = ideaService.saveAttachment(other.getId(), "c.txt", "text/plain", 1, new byte[] {'c'});

        assertThat(ideaService.delete(idea.getId())).isTrue();

        assertThat(files.resolve(a.getStoragePath()).getParent()).doesNotExist();
        assertThat(files.resolve(kept.getStoragePath())).exists();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idea_attachments", Long.class))
                .isEqualTo(1);
    }

    @Test
    void fileIsDiscardedWhenTheRowCannotBeSaved() throws Exception {
        // No such idea: the foreign key (V10) rejects the row after the file was written.
        assertThatThrownBy(() -> ideaService.saveAttachment(424242L, "a.txt", "text/plain", 1, new byte[] {'a'}))
                .isInstanceOf(RuntimeException.class);

        Path dir = files.resolve("idea-attachments/424242");
        if (Files.exists(dir)) {
            try (Stream<Path> left = Files.list(dir)) {
                assertThat(left).isEmpty();
            }
        }
    }
}

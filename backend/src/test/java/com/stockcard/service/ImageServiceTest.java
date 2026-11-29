package com.stockcard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stockcard.entity.StockImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Editor image bytes live in app.files.dir/images (D3b). */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({ImageService.class, AttachmentStorage.class})
class ImageServiceTest {

    @TempDir
    static Path files;

    @DynamicPropertySource
    static void filesDir(DynamicPropertyRegistry registry) {
        registry.add("app.files.dir", files::toString);
    }

    @Autowired
    ImageService imageService;

    @Test
    void uploadWritesAFileThatGetReadsBack() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0, 1};

        StockImage saved = imageService.save("image/png", png);

        assertThat(saved.getStoragePath()).startsWith("images/");
        assertThat(files.resolve(saved.getStoragePath())).hasBinaryContent(png);
        ImageService.Image loaded = imageService.get(saved.getId()).orElseThrow();
        assertThat(loaded.contentType()).isEqualTo("image/png");
        assertThat(loaded.data()).isEqualTo(png);
        assertThat(imageService.get(999_999L)).isEmpty();
    }

    @Test
    void missingFileIsReportedAsNotFound() throws Exception {
        StockImage saved = imageService.save("image/png", new byte[] {1});
        Files.delete(files.resolve(saved.getStoragePath()));

        assertThat(imageService.get(saved.getId())).isEmpty();
    }

    @Test
    void fileIsRemovedWhenTheRowCannotBeSaved() throws Exception {
        long before = countImageFiles();

        assertThatThrownBy(() -> imageService.save(null, new byte[] {1, 2})).isInstanceOf(RuntimeException.class);

        assertThat(countImageFiles()).isEqualTo(before);
    }

    private static long countImageFiles() throws Exception {
        Path dir = files.resolve("images");
        if (!Files.isDirectory(dir)) return 0;
        try (Stream<Path> all = Files.list(dir)) {
            return all.count();
        }
    }
}

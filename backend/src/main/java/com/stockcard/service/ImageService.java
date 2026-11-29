package com.stockcard.service;

import com.stockcard.entity.StockImage;
import com.stockcard.repository.StockImageRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Editor images: the bytes are files under {@code app.files.dir}/images (D3b), the row keeps type and path. */
@Service
@RequiredArgsConstructor
public class ImageService {

    private static final Logger log = LoggerFactory.getLogger(ImageService.class);

    public record Image(String contentType, byte[] data) {}

    private final StockImageRepository repo;
    private final AttachmentStorage storage;

    /** The file is written first, so a row (and therefore a backup that contains it) always has its file. */
    public StockImage save(String contentType, byte[] data) {
        String path = storage.storeImage(data);
        try {
            StockImage img = new StockImage();
            img.setContentType(contentType);
            img.setStoragePath(path);
            return repo.save(img);
        } catch (RuntimeException e) {
            storage.discard(path);
            throw e;
        }
    }

    /** Empty when there is no such image or its file is missing. */
    public Optional<Image> get(Long id) {
        return repo.findById(id).flatMap(img -> {
            Optional<byte[]> bytes = storage.read(img.getStoragePath());
            if (bytes.isEmpty()) log.error("Image {} has no file at {}", id, img.getStoragePath());
            return bytes.map(b -> new Image(img.getContentType(), b));
        });
    }
}

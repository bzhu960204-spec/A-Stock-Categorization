package com.stockcard.controller;

import com.stockcard.dto.IdeaDto;
import com.stockcard.entity.Idea;
import com.stockcard.entity.IdeaAttachment;
import com.stockcard.entity.IdeaCategory;
import com.stockcard.entity.IdeaComment;
import com.stockcard.service.IdeaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/ideas")
public class IdeaController extends DocEntryController<Idea, IdeaCategory, IdeaDto> {

    private static final Logger log = LoggerFactory.getLogger(IdeaController.class);

    private final IdeaService ideaService;

    public IdeaController(IdeaService ideaService) {
        super(ideaService);
        this.ideaService = ideaService;
    }

    @Override
    protected IdeaDto toDto(Idea idea) {
        return IdeaDto.from(idea);
    }

    // ── Category archive ──────────────────────────────────────────────────────

    @PatchMapping("/categories/{id}/archive")
    public ResponseEntity<IdeaCategory> archiveCategory(@PathVariable Long id) {
        return ideaService
                .archiveCategory(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PatchMapping("/categories/{id}/unarchive")
    public ResponseEntity<IdeaCategory> unarchiveCategory(@PathVariable Long id) {
        return ideaService
                .unarchiveCategory(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // ── Archive ─────────────────────────────────────────────────

    @GetMapping("/archived")
    public List<IdeaDto> getArchivedIdeas() {
        return toDtos(ideaService.getArchived());
    }

    @PatchMapping("/{id}/archive")
    public ResponseEntity<IdeaDto> archiveIdea(@PathVariable Long id) {
        return ideaService
                .setArchived(id, true)
                .map(idea -> ResponseEntity.ok(toDto(idea)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PatchMapping("/{id}/unarchive")
    public ResponseEntity<IdeaDto> unarchiveIdea(@PathVariable Long id) {
        return ideaService
                .setArchived(id, false)
                .map(idea -> ResponseEntity.ok(toDto(idea)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // ── Attachment endpoints ──────────────────────────────────────────────────

    @Data
    @NullMarked
    static class AttachmentDto {
        private Long id;
        private Long ideaId;
        private String fileName;
        private String contentType;
        private Long fileSize;
        private String createdAt;

        static AttachmentDto from(IdeaAttachment a) {
            AttachmentDto dto = new AttachmentDto();
            dto.id = a.getId();
            dto.ideaId = a.getIdeaId();
            dto.fileName = a.getFileName();
            dto.contentType = a.getContentType();
            dto.fileSize = a.getFileSize();
            dto.createdAt = a.getCreatedAt() != null ? a.getCreatedAt().toString() : null;
            return dto;
        }
    }

    @GetMapping("/{ideaId}/attachments")
    public ResponseEntity<List<AttachmentDto>> listAttachments(@PathVariable Long ideaId) {
        return ideaService
                .listAttachments(ideaId)
                .map(list ->
                        ResponseEntity.ok(list.stream().map(AttachmentDto::from).collect(Collectors.toList())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping(value = "/{ideaId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AttachmentDto> uploadAttachment(
            @PathVariable Long ideaId, @RequestParam("file") MultipartFile file) throws IOException {
        if (!ideaService.exists(ideaId)) {
            return ResponseEntity.notFound().build();
        }
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unnamed";
        String contentType = file.getContentType() != null ? file.getContentType() : "application/octet-stream";
        IdeaAttachment saved =
                ideaService.saveAttachment(ideaId, fileName, contentType, file.getSize(), file.getBytes());
        return ResponseEntity.ok(AttachmentDto.from(saved));
    }

    @GetMapping("/{ideaId}/attachments/{attachmentId}/download")
    public ResponseEntity<byte[]> downloadAttachment(@PathVariable Long ideaId, @PathVariable Long attachmentId) {
        return ideaService
                .getAttachment(ideaId, attachmentId)
                .map(a -> {
                    byte[] data = ideaService.readAttachment(a).orElseThrow(() -> {
                        log.error("Attachment {} of idea {} has no file at {}", a.getId(), ideaId, a.getStoragePath());
                        return new ResponseStatusException(HttpStatus.NOT_FOUND, "附件文件不存在");
                    });
                    String fileName =
                            a.getFileName() == null || a.getFileName().isBlank() ? "attachment" : a.getFileName();
                    ContentDisposition disposition = ContentDisposition.attachment()
                            .filename(fileName, StandardCharsets.UTF_8)
                            .build();
                    return ResponseEntity.ok()
                            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                            .contentType(MediaType.parseMediaType(a.getContentType()))
                            .contentLength(a.getFileSize())
                            .body(data);
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{ideaId}/attachments/{attachmentId}")
    public ResponseEntity<Void> deleteAttachment(@PathVariable Long ideaId, @PathVariable Long attachmentId) {
        return ideaService.deleteAttachment(ideaId, attachmentId)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }

    // ── Comment endpoints ─────────────────────────────────────────────────────

    @Data
    @NoArgsConstructor
    static class CommentPayload {
        @NotBlank
        private String content;
    }

    @Data
    @NullMarked
    static class CommentDto {
        private Long id;
        private Long ideaId;
        private String content;
        private String createdAt;
        private String updatedAt;

        static CommentDto from(IdeaComment c) {
            CommentDto dto = new CommentDto();
            dto.id = c.getId();
            dto.ideaId = c.getIdeaId();
            dto.content = c.getContent();
            dto.createdAt = c.getCreatedAt() != null ? c.getCreatedAt().toString() : null;
            dto.updatedAt = c.getUpdatedAt() != null ? c.getUpdatedAt().toString() : null;
            return dto;
        }
    }

    @GetMapping("/{ideaId}/comments")
    public ResponseEntity<List<CommentDto>> listComments(@PathVariable Long ideaId) {
        return ideaService
                .listComments(ideaId)
                .map(list ->
                        ResponseEntity.ok(list.stream().map(CommentDto::from).collect(Collectors.toList())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{ideaId}/comments")
    public ResponseEntity<CommentDto> createComment(
            @PathVariable Long ideaId, @Valid @RequestBody CommentPayload payload) {
        if (!ideaService.exists(ideaId)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(CommentDto.from(ideaService.createComment(ideaId, payload.getContent())));
    }

    @PutMapping("/{ideaId}/comments/{commentId}")
    public ResponseEntity<CommentDto> updateComment(
            @PathVariable Long ideaId, @PathVariable Long commentId, @Valid @RequestBody CommentPayload payload) {
        return ideaService
                .updateComment(ideaId, commentId, payload.getContent())
                .map(c -> ResponseEntity.ok(CommentDto.from(c)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{ideaId}/comments/{commentId}")
    public ResponseEntity<Void> deleteComment(@PathVariable Long ideaId, @PathVariable Long commentId) {
        return ideaService.deleteComment(ideaId, commentId)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }
}

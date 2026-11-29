package com.stockcard.controller;

import com.stockcard.dto.MoveRequest;
import com.stockcard.dto.RatingRequest;
import com.stockcard.dto.SectorReportRequest;
import com.stockcard.dto.SectorRequest;
import com.stockcard.entity.Sector;
import com.stockcard.entity.SectorReport;
import com.stockcard.service.ResearchService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.stream.Collectors;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/research")
@RequiredArgsConstructor
public class ResearchController {

    private final ResearchService researchService;

    // ===== Sector APIs =====

    @GetMapping("/sectors")
    public List<Sector> getAllSectors() {
        return researchService.getAllSectors();
    }

    @PostMapping("/sectors")
    public Sector createSector(@Valid @RequestBody SectorRequest payload) {
        Sector sector = new Sector();
        sector.setName(payload.trimmedName());
        return researchService
                .createSector(sector)
                .orElseThrow(
                        () -> new ResponseStatusException(HttpStatus.CONFLICT, "行业「" + payload.trimmedName() + "」已存在"));
    }

    @PutMapping("/sectors/{id}")
    public ResponseEntity<Sector> updateSector(@PathVariable Long id, @Valid @RequestBody SectorRequest payload) {
        return researchService
                .updateSector(id, payload.trimmedName())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/sectors/{id}")
    public ResponseEntity<Void> deleteSector(@PathVariable Long id) {
        return switch (researchService.deleteSector(id)) {
            case NOT_FOUND -> ResponseEntity.notFound().build();
            case HAS_REPORTS -> throw new ResponseStatusException(HttpStatus.CONFLICT, "该行业下还有研报，无法删除");
            case DELETED -> ResponseEntity.ok().build();
        };
    }

    @PatchMapping("/sectors/{id}/archive")
    public ResponseEntity<Sector> archiveSector(@PathVariable Long id) {
        return researchService
                .archiveSector(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PatchMapping("/sectors/{id}/unarchive")
    public ResponseEntity<Sector> unarchiveSector(@PathVariable Long id) {
        return researchService
                .unarchiveSector(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // ===== SectorReport APIs =====

    @Data
    @NullMarked // API docs: every property present; @Nullable ones may be null (see OpenApiConfig)
    static class ReportDto {
        private Long id;
        private Long sectorId;
        private String sectorName;
        private String title;
        private @Nullable String content;
        private @Nullable String source;
        private @Nullable String reportDate;
        private @Nullable String category;
        private int rating;
        private boolean archived;
        private @Nullable String archivedAt;
        private String createdAt;
        private String updatedAt;

        static ReportDto from(SectorReport r) {
            ReportDto dto = new ReportDto();
            dto.id = r.getId();
            dto.sectorId = r.getSector().getId();
            dto.sectorName = r.getSector().getName();
            dto.title = r.getTitle();
            dto.content = r.getContent();
            dto.source = r.getSource();
            dto.reportDate = r.getReportDate();
            dto.category = r.getCategory();
            dto.rating = r.getRating();
            dto.archived = r.isArchived();
            dto.archivedAt = r.getArchivedAt() != null ? r.getArchivedAt().toString() : null;
            dto.createdAt = r.getCreatedAt() != null ? r.getCreatedAt().toString() : null;
            dto.updatedAt = r.getUpdatedAt() != null ? r.getUpdatedAt().toString() : null;
            return dto;
        }
    }

    @GetMapping("/sectors/{sectorId}/reports")
    public ResponseEntity<List<ReportDto>> getReports(@PathVariable Long sectorId) {
        return researchService
                .getReports(sectorId)
                .map(list ->
                        ResponseEntity.ok(list.stream().map(ReportDto::from).collect(Collectors.toList())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/reports")
    public List<ReportDto> getAllReports() {
        return researchService.getAllActiveReports().stream()
                .map(ReportDto::from)
                .collect(Collectors.toList());
    }

    @PostMapping("/sectors/{sectorId}/reports")
    public ResponseEntity<ReportDto> createReport(
            @PathVariable Long sectorId, @Valid @RequestBody SectorReportRequest payload) {
        return researchService
                .createReport(
                        sectorId,
                        payload.title(),
                        payload.content(),
                        payload.source(),
                        payload.reportDate(),
                        payload.category(),
                        payload.rating())
                .map(report -> ResponseEntity.ok(ReportDto.from(report)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping("/sectors/{sectorId}/reports/{reportId}")
    public ResponseEntity<ReportDto> updateReport(
            @PathVariable Long sectorId, @PathVariable Long reportId, @Valid @RequestBody SectorReportRequest payload) {
        return researchService
                .updateReport(
                        sectorId,
                        reportId,
                        payload.title(),
                        payload.content(),
                        payload.source(),
                        payload.reportDate(),
                        payload.category(),
                        payload.rating(),
                        payload.targetSectorId())
                .map(report -> ResponseEntity.ok(ReportDto.from(report)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PatchMapping("/sectors/{sectorId}/reports/{reportId}/move")
    public ResponseEntity<ReportDto> moveReport(
            @PathVariable Long sectorId, @PathVariable Long reportId, @Valid @RequestBody MoveRequest payload) {
        return researchService
                .moveReport(sectorId, reportId, payload.targetSectorId())
                .map(report -> ResponseEntity.ok(ReportDto.from(report)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PatchMapping("/sectors/{sectorId}/reports/{reportId}/rating")
    public ResponseEntity<ReportDto> updateReportRating(
            @PathVariable Long sectorId, @PathVariable Long reportId, @Valid @RequestBody RatingRequest payload) {
        return researchService
                .updateReportRating(sectorId, reportId, payload.rating())
                .map(report -> ResponseEntity.ok(ReportDto.from(report)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/sectors/{sectorId}/reports/{reportId}")
    public ResponseEntity<Void> deleteReport(@PathVariable Long sectorId, @PathVariable Long reportId) {
        return researchService.deleteReport(sectorId, reportId)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }

    // ===== Archive =====
    @GetMapping("/reports/archived")
    public List<ReportDto> getArchivedReports() {
        return researchService.getArchivedReports().stream()
                .map(ReportDto::from)
                .collect(Collectors.toList());
    }

    @PatchMapping("/sectors/{sectorId}/reports/{reportId}/archive")
    public ResponseEntity<ReportDto> archiveReport(@PathVariable Long sectorId, @PathVariable Long reportId) {
        return researchService
                .setReportArchived(sectorId, reportId, true)
                .map(report -> ResponseEntity.ok(ReportDto.from(report)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PatchMapping("/sectors/{sectorId}/reports/{reportId}/unarchive")
    public ResponseEntity<ReportDto> unarchiveReport(@PathVariable Long sectorId, @PathVariable Long reportId) {
        return researchService
                .setReportArchived(sectorId, reportId, false)
                .map(report -> ResponseEntity.ok(ReportDto.from(report)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // ===== Global search across all sectors =====
    @GetMapping("/reports/search")
    public List<ReportDto> searchReports(@RequestParam String keyword) {
        String kw = keyword.trim().toLowerCase();
        if (kw.isEmpty()) return List.of();
        return researchService.searchReports(kw).stream().map(ReportDto::from).collect(Collectors.toList());
    }
}

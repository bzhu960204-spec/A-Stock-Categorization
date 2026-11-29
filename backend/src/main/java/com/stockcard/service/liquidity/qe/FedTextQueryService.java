package com.stockcard.service.liquidity.qe;

import com.stockcard.entity.FedTextEvent;
import com.stockcard.repository.FedTextEventRepository;
import com.stockcard.service.liquidity.qe.QeRadarService.TextDetail;
import com.stockcard.service.liquidity.qe.QeRadarService.TextSummary;
import java.util.Arrays;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Reading the stored Fed texts for the radar's text tab (split out of QeRadarService, L-B6). */
@Component
class FedTextQueryService {

    private static final int MAX_TEXTS = 500;

    private final FedTextEventRepository textRepo;
    private final ObjectMapper mapper;

    FedTextQueryService(FedTextEventRepository textRepo, ObjectMapper mapper) {
        this.textRepo = textRepo;
        this.mapper = mapper;
    }

    List<TextSummary> texts(int limit) {
        return textRepo
                .findAllByOrderByDocDateDescIdDesc(PageRequest.of(0, Math.max(1, Math.min(limit, MAX_TEXTS))))
                .stream()
                .map(FedTextQueryService::toSummary)
                .toList();
    }

    TextDetail text(Long id) {
        FedTextEvent e =
                textRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "文本不存在"));
        return new TextDetail(
                e.getId(),
                e.getDocDate(),
                e.getTitle(),
                e.getUrl(),
                e.getDocType(),
                categoriesOf(e.getCategories()),
                e.getStance(),
                e.getBody(),
                readJson(e.getHits()),
                e.getDirective(),
                e.getDirectiveChanges() == null ? null : readJson(e.getDirectiveChanges()));
    }

    private JsonNode readJson(String json) {
        try {
            return mapper.readTree(json);
        } catch (JacksonException e) {
            throw new IllegalStateException("联储文本数据损坏", e);
        }
    }

    static TextSummary toSummary(FedTextEventRepository.Summary s) {
        return new TextSummary(
                s.getId(),
                s.getDocDate(),
                s.getTitle(),
                s.getUrl(),
                s.getDocType(),
                categoriesOf(s.getCategories()),
                s.getStance(),
                s.getDirectiveChanges() != null && !s.getDirectiveChanges().isBlank());
    }

    static List<String> categoriesOf(String csv) {
        return csv == null || csv.isBlank()
                ? List.of()
                : Arrays.stream(csv.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .toList();
    }
}

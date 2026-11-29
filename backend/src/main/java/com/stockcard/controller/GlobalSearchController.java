package com.stockcard.controller;

import com.stockcard.dto.GlobalSearch;
import com.stockcard.service.GlobalSearchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Global search behind the Ctrl+K palette, see {@link GlobalSearchService}. */
@RestController
@RequestMapping("/api/search")
public class GlobalSearchController {

    private final GlobalSearchService searchService;

    public GlobalSearchController(GlobalSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping
    public GlobalSearch.Response globalSearch(@RequestParam(defaultValue = "") String q) {
        return searchService.search(q);
    }
}

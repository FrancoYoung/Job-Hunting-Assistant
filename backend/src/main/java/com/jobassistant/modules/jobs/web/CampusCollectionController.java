package com.jobassistant.modules.jobs.web;

import com.jobassistant.modules.jobs.service.CampusCollectionService;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/jobs/admin/public-collection")
public class CampusCollectionController {
    private final CampusCollectionService service;
    public CampusCollectionController(CampusCollectionService service) { this.service = service; }
    public record Selection(List<String> sources) {}
    @GetMapping("/sources") public ApiResponse<?> sources() { return ApiResponse.ok(service.sources()); }
    @GetMapping("/runs") public ApiResponse<?> runs() { return ApiResponse.ok(service.runs()); }
    @PostMapping("/runs") public ApiResponse<?> start(@RequestBody Selection input) { return ApiResponse.ok(service.start(input.sources())); }
}

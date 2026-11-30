package com.example.one_stop_network.evaluation.material;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/evaluation/watermark-style")
public class WatermarkStyleController {
    private final WatermarkStyleService service;

    public WatermarkStyleController(WatermarkStyleService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<WatermarkStyle> get() {
        return ResponseEntity.ok(service.viewForAdmin());
    }

    @PutMapping
    public ResponseEntity<WatermarkStyle> update(@RequestBody WatermarkStyleService.Input input) {
        return ResponseEntity.ok(service.update(input));
    }
}

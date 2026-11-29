package com.example.one_stop_network.evaluation.material;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;

@RestController
@RequestMapping("/api/evaluation")
public class EvaluationMaterialController {
    private final EvaluationMaterialService service;
    public EvaluationMaterialController(EvaluationMaterialService service) { this.service = service; }
    @PostMapping(value = "/submissions/{id}/materials", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public EvaluationMaterialService.View upload(@PathVariable Long id, @RequestParam("file") MultipartFile file) { return service.upload(id, file); }
    @GetMapping("/submissions/{id}/materials")
    public List<EvaluationMaterialService.View> list(@PathVariable Long id) { return service.list(id); }
    @GetMapping("/materials/{id}/preview")
    public ResponseEntity<byte[]> preview(@PathVariable Long id) {
        var material = service.preview(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(material.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(material.getFilename()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox; default-src 'none'")
                .cacheControl(CacheControl.noStore()).body(material.getContent());
    }
    @DeleteMapping("/materials/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) { service.delete(id); }
}

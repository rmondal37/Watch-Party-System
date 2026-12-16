package com.watchparty.streaming;

import com.watchparty.common.Video;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/stream/videos")
public class CatalogController {
    private final VideoCatalog catalog;

    public CatalogController(VideoCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public List<Video> all() {
        return catalog.all();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Video> one(@PathVariable String id) {
        return ResponseEntity.of(catalog.find(id));
    }
}

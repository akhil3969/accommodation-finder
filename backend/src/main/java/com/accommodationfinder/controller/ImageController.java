package com.accommodationfinder.controller;

import com.accommodationfinder.security.SecurityUtils;
import com.accommodationfinder.service.ImageStorageService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;

/** Listing photos are public; this endpoint must never accept identity documents. */
@RestController
@RequestMapping("/api/images")
public class ImageController {
    private final ImageStorageService storage;
    public ImageController(ImageStorageService storage) { this.storage = storage; }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('LANDLORD','ADMIN')")
    public ResponseEntity<Map<String, String>> upload(@RequestParam("file") MultipartFile file) throws IOException {
        return ResponseEntity.status(201).body(Map.of("url", storage.store(file, SecurityUtils.requireCurrentUser())));
    }

    @GetMapping("/{name}")
    public ResponseEntity<Resource> photo(@PathVariable String name,
                                          @RequestParam(defaultValue = "false") boolean small) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                // Every upload gets a new random name, so a photo at a given URL never changes.
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .body(new FileSystemResource(small ? storage.findSmall(name) : storage.find(name)));
    }
}

package org.booklore.tsundoku.publicdomain;

import lombok.RequiredArgsConstructor;
import org.booklore.tsundoku.publicdomain.PublicDomainService.Download;
import org.booklore.tsundoku.publicdomain.PublicDomainService.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Public domain ebooks (hl-67n.105.4): any signed-in user may browse and add; the service holds the checks. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/tsundoku/public-domain")
public class PublicDomainController {

    private final PublicDomainService service;

    /** Every signed-in user: the menu shows Public Domain only when it is offered (Jarod 12-10, hl-67n.106.1.12). */
    @GetMapping("/available")
    public java.util.Map<String, Boolean> available() {
        return java.util.Map.of("available", service.available());
    }

    @GetMapping("/titles")
    public Page titles(@RequestParam(defaultValue = "gutenberg") String source, @RequestParam(required = false) String q,
                       @RequestParam(required = false) String language, @RequestParam(defaultValue = "0") int page) {
        return service.search(source, q, language, page);
    }

    // Adding puts a book in the library with no one approving it, so it takes the upload right (Jarod, 12-10,
    // hl-67n.106.1.10); browsing stays open to every signed-in user.
    @PreAuthorize("@securityUtil.canUpload() or @securityUtil.isAdmin()")
    @PostMapping("/titles/{source}/{id}/add")
    public Download add(@PathVariable String source, @PathVariable String id) {
        return service.add(source, id);
    }

    @GetMapping("/downloads")
    public List<Download> downloads() {
        return service.downloads();
    }
}

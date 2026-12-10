package org.booklore.tsundoku.gallery;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.booklore.tsundoku.gallery.GalleryDtos.Added;
import org.booklore.tsundoku.gallery.GalleryDtos.AllowUnofficial;
import org.booklore.tsundoku.gallery.GalleryDtos.Detail;
import org.booklore.tsundoku.gallery.GalleryDtos.Enabled;
import org.booklore.tsundoku.gallery.GalleryDtos.Gallery;
import org.booklore.tsundoku.gallery.GalleryDtos.Preview;
import org.booklore.tsundoku.gallery.GalleryDtos.SettingsUpdate;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** The integrations gallery, for admins (hl-67n.105). Services fetch their settings through IntegrationApiController. */
@Tag(name = "Tsundoku: integrations gallery", description = "Browse, add, set up and remove integrations (admins)")
@RequestMapping("/api/v1/tsundoku/gallery")
@Validated
@RestController
@RequiredArgsConstructor
@PreAuthorize("@securityUtil.isAdmin()")
public class GalleryAdminController {

    private final GalleryService gallery;

    @Operation(summary = "What can be added, and what is added")
    @GetMapping
    public ResponseEntity<Gallery> list() {
        return ResponseEntity.ok(gallery.gallery());
    }

    @Operation(summary = "Fetch the official list now")
    @PostMapping("/refresh")
    public ResponseEntity<Gallery> refresh() {
        return ResponseEntity.ok(gallery.refresh());
    }

    @Operation(summary = "Allow or refuse integrations loaded from a file")
    @PutMapping("/allow-unofficial")
    public ResponseEntity<Gallery> allowUnofficial(@RequestBody AllowUnofficial body) {
        return ResponseEntity.ok(gallery.setAllowUnofficial(body.allow()));
    }

    @Operation(summary = "Check an integration from the official list before adding or updating it")
    @GetMapping("/available/{manifestId}")
    public ResponseEntity<Preview> preview(@PathVariable String manifestId) {
        return ResponseEntity.ok(gallery.preview(manifestId));
    }

    @Operation(summary = "Add an integration from the official list")
    @PostMapping("/available/{manifestId}/add")
    public ResponseEntity<Added> add(@PathVariable String manifestId) {
        return ResponseEntity.ok(withUrl(gallery.add(manifestId)));
    }

    @Operation(summary = "Check a manifest file (the body) before adding it")
    @PostMapping("/file/preview")
    public ResponseEntity<Preview> previewFile(@RequestBody byte[] manifest) {
        return ResponseEntity.ok(gallery.previewFile(manifest));
    }

    @Operation(summary = "Add an integration from a manifest file (the body); needs unofficial integrations allowed")
    @PostMapping("/file/add")
    public ResponseEntity<Added> addFile(@RequestBody byte[] manifest) {
        return ResponseEntity.ok(withUrl(gallery.addFile(manifest)));
    }

    @Operation(summary = "One added integration: its settings panel")
    @GetMapping("/installed/{id}")
    public ResponseEntity<Detail> detail(@PathVariable long id) {
        return ResponseEntity.ok(withUrl(gallery.detail(id)));
    }

    @Operation(summary = "Save an integration's settings")
    @PutMapping("/installed/{id}/settings")
    public ResponseEntity<Detail> save(@PathVariable long id, @RequestBody SettingsUpdate update) {
        return ResponseEntity.ok(withUrl(gallery.saveSettings(id, update)));
    }

    @Operation(summary = "Switch an integration on or off")
    @PutMapping("/installed/{id}/enabled")
    public ResponseEntity<Detail> enabled(@PathVariable long id, @RequestBody Enabled body) {
        return ResponseEntity.ok(withUrl(gallery.setEnabled(id, body.enabled())));
    }

    @Operation(summary = "Update to the official list's newer version, keeping settings")
    @PostMapping("/installed/{id}/update")
    public ResponseEntity<Detail> update(@PathVariable long id) {
        return ResponseEntity.ok(withUrl(gallery.update(id)));
    }

    @Operation(summary = "A new token for a service integration; the old one stops working")
    @PostMapping("/installed/{id}/token")
    public ResponseEntity<Added> newToken(@PathVariable long id) {
        return ResponseEntity.ok(withUrl(gallery.newToken(id)));
    }

    @Operation(summary = "Remove an integration (a service's token is revoked; books it added stay)")
    @DeleteMapping("/installed/{id}")
    public ResponseEntity<Void> remove(@PathVariable long id) {
        gallery.remove(id);
        return ResponseEntity.noContent().build();
    }

    // the compose snippet names Tsundoku as the admin reaches it
    private static String url() {
        return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }

    private static Detail withUrl(Detail d) {
        return d == null || d.compose() == null ? d : new Detail(d.integration(), d.manifest(), d.values(), d.secretsSet(), d.sources(),
                d.compose().replace("${TSUNDOKU_URL}", url()));
    }

    private static Added withUrl(Added a) {
        if (a == null) return null;
        return new Added(withUrl(a.detail()), a.token(),
                a.composeWithToken() == null ? null : a.composeWithToken().replace("${TSUNDOKU_URL}", url()));
    }
}

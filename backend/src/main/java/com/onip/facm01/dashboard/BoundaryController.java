package com.onip.facm01.dashboard;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

// Contours de la carte du tableau de bord (cf. BoundaryService) : GeoJSON avec les chiffres de
// chaque contour, et export CSV pour l'équipe statistique. Mêmes droits que la carte elle-même
// (règle générale GET /dashboard/** de SecurityConfig).
@RestController
public class BoundaryController {

    private final BoundaryService boundaryService;

    public BoundaryController(BoundaryService boundaryService) {
        this.boundaryService = boundaryService;
    }

    @GetMapping(value = "/dashboard/boundaries/{level}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ObjectNode boundaries(@PathVariable String level) {
        return boundaryService.geoJson(BoundaryService.Level.of(level));
    }

    @GetMapping("/dashboard/boundaries/{level}/export.csv")
    public ResponseEntity<byte[]> export(@PathVariable String level) {
        BoundaryService.Level l = BoundaryService.Level.of(level);
        String filename = "statistiques-" + l.id + "-" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(boundaryService.csv(l).getBytes(StandardCharsets.UTF_8));
    }
}

package com.onip.facm01.agent;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Dernière version de l'app mobile : l'app la compare à la sienne et propose la mise à jour. */
@RestController
@RequestMapping("/api/app")
public class MobileAppController {

    private final MobileAppTracker tracker;

    public MobileAppController(MobileAppTracker tracker) {
        this.tracker = tracker;
    }

    @GetMapping("/latest")
    public MobileAppTracker.Latest latest() {
        return tracker.latest();
    }
}

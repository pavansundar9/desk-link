package com.desklink.desktop.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class InfoController {

    @GetMapping("/info")
    public Map<String, Object> info() {
        String host = System.getenv().getOrDefault("COMPUTERNAME", "DeskLink PC");
        return Map.of("name", host, "protocolVersion", 1);
    }
}
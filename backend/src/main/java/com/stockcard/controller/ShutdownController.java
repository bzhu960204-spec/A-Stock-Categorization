package com.stockcard.controller;

import com.stockcard.service.AppShutdown;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Used by stop-dev.ps1 / start-dev.ps1 to stop the backend without killing it (D2c). */
@RestController
@RequestMapping("/api/admin")
public class ShutdownController {

    private final AppShutdown shutdown;

    public ShutdownController(AppShutdown shutdown) {
        this.shutdown = shutdown;
    }

    @PostMapping("/shutdown")
    public ResponseEntity<Map<String, Object>> shutdown(HttpServletRequest request) {
        if (!isLocal(request)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只能从本机关闭应用");
        }
        boolean started = shutdown.request();
        return ResponseEntity.accepted().body(Map.of("pid", shutdown.pid(), "message", started ? "正在关闭" : "已在关闭中"));
    }

    /** Loopback and not relayed by a proxy that says so (the Vite dev proxy forwards from 127.0.0.1 as well). */
    static boolean isLocal(HttpServletRequest request) {
        if (request.getHeader("X-Forwarded-For") != null) return false;
        try {
            return InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}

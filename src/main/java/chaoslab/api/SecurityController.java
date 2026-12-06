package chaoslab.api;

import chaoslab.api.dto.ApiResponse;
import chaoslab.security.SecurityConfig;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contrôleur REST exposant uniquement l'état public de la configuration de sécurité (aucun secret exposé).
 */
@RestController
@RequestMapping("/api/security")
public class SecurityController {

    @GetMapping("/status")
    public ApiResponse<SecurityConfig.SecurityStatusSummary> getSecurityStatus() {
        return ApiResponse.ok("État de la couche sécurité ChaosLab 2.0",
                SecurityConfig.getPublicStatusSummary());
    }
}

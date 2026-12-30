package dev.koikoi.demoapi.auth;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/otp")
public class OtpSendController {

    @PostMapping("/send")
    public OtpSendResponse send(@Valid @RequestBody OtpSendRequest request) {
        return new OtpSendResponse(UUID.randomUUID().toString(), "queued", "mock");
    }
}

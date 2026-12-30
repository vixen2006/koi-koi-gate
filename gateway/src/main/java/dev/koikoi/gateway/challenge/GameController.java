package dev.koikoi.gateway.challenge;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
public class GameController {

    @GetMapping(value = "/_koi/", produces = MediaType.TEXT_HTML_VALUE)
    public Mono<Resource> game() {
        ClassPathResource page = new ClassPathResource("static/_koi/index.html");
        if (!page.exists()) {
            return Mono.error(new IllegalStateException(
                    "The Koi-Koi game assets have not been built"));
        }
        return Mono.just(page);
    }
}

package dev.koikoi.gateway;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
public class DashboardController {

    @GetMapping(value = "/dashboard/", produces = MediaType.TEXT_HTML_VALUE)
    public Mono<Resource> dashboard() {
        ClassPathResource page = new ClassPathResource("static/dashboard/index.html");
        if (!page.exists()) {
            return Mono.error(new IllegalStateException(
                    "The decision dashboard assets have not been built"));
        }
        return Mono.just(page);
    }
}

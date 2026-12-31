package dev.koikoi.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayRoutes {

    @Bean
    RouteLocator demoApiRoute(
            RouteLocatorBuilder builder,
            @Value("${koikoi.demo-api-url:http://localhost:8081}") String demoApiUrl) {
        return builder.routes()
                .route("demo-api", route -> route
                        .path("/api/**")
                        .uri(demoApiUrl))
                .route("dashboard-api", route -> route
                        .path("/dashboard-api/**")
                        .uri(demoApiUrl))
                .build();
    }
}

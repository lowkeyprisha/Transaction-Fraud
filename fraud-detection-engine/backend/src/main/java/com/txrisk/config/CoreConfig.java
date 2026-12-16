package com.txrisk.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.txrisk.common.Tsid;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;

@Configuration
@EnableCaching
public class CoreConfig {

    @Bean
    public Tsid tsid(EngineProperties properties) {
        return new Tsid(properties.nodeId());
    }

    /** Dedicated pool for long-running benchmark jobs (job runner + persistence writer). */
    @Bean(destroyMethod = "shutdownNow")
    public ExecutorService benchmarkExecutor() {
        AtomicInteger counter = new AtomicInteger();
        return Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "benchmark-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @Bean
    public WebMvcConfigurer corsConfigurer(EngineProperties properties) {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                // Origin patterns (e.g. "http://localhost:[*]") so the console works on whatever local port it is
                // served from (Vite dev 5173, preview 4173, nginx 3000/80); browsers send Origin on POST/PUT
                // even through a same-origin proxy, and Spring rejects unknown origins with 403.
                registry.addMapping("/api/**")
                        .allowedOriginPatterns(properties.corsAllowedOrigins().toArray(String[]::new))
                        .allowedMethods("GET", "POST", "PUT", "OPTIONS")
                        .allowedHeaders("*")
                        .maxAge(3600);
            }
        };
    }

    @Bean
    public OpenAPI fraudEngineOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Transaction Risk Analyser - Fraud Detection Engine")
                .version("1.0.0")
                .description("Real-time transaction scoring with a pluggable rule engine, a 100K-transaction "
                        + "benchmark harness and a SHA-256 hash-chained, append-only audit ledger.")
                .license(new License().name("MIT")));
    }
}

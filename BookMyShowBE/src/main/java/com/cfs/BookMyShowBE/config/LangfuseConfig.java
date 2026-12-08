package com.cfs.BookMyShowBE.config;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

@Configuration
public class LangfuseConfig {

    private static final Logger log = LoggerFactory.getLogger(LangfuseConfig.class);

    private SdkTracerProvider tracerProvider;

    @Bean
    public OpenTelemetry langfuseOpenTelemetry(
            @Value("${langfuse.public-key:}") String publicKey,
            @Value("${langfuse.secret-key:}") String secretKey,
            @Value("${langfuse.base-url:https://cloud.langfuse.com}") String baseUrl) {

        if (publicKey == null || publicKey.isBlank()
                || secretKey == null || secretKey.isBlank()
                || publicKey.startsWith("test_")
                || secretKey.startsWith("test_")) {
            log.info("Langfuse tracing disabled (LANGFUSE_PUBLIC_KEY / LANGFUSE_SECRET_KEY not configured)");
            return OpenTelemetry.noop();
        }

        String normalizedBase = (baseUrl == null || baseUrl.isBlank())
                ? "https://cloud.langfuse.com"
                : baseUrl.replaceAll("/+$", "");
        String otlpEndpoint = normalizedBase + "/api/public/otel/v1/traces";

        String credentials = publicKey.trim() + ":" + secretKey.trim();
        String basicAuth = "Basic " + Base64.getEncoder()
                .encodeToString(credentials.getBytes(StandardCharsets.UTF_8));

        OtlpHttpSpanExporter spanExporter = OtlpHttpSpanExporter.builder()
                .setEndpoint(otlpEndpoint)
                .addHeader("Authorization", basicAuth)
                .setTimeout(Duration.ofSeconds(10))
                .build();

        Resource resource = Resource.getDefault().merge(
                Resource.create(Attributes.of(AttributeKey.stringKey("service.name"), "BookMyShowBE")));

        this.tracerProvider = SdkTracerProvider.builder()
                .setResource(resource)
                .addSpanProcessor(BatchSpanProcessor.builder(spanExporter)
                        .setScheduleDelay(Duration.ofSeconds(2))
                        .build())
                .build();

        log.info("Langfuse OpenTelemetry tracing enabled -> {}", otlpEndpoint);
        return OpenTelemetrySdk.builder()
                .setTracerProvider(this.tracerProvider)
                .build();
    }

    @Bean
    public Tracer langfuseTracer(OpenTelemetry langfuseOpenTelemetry) {
        return langfuseOpenTelemetry.getTracer("com.cfs.BookMyShowBE.ai", "1.0.0");
    }

    public void forceFlush() {
        if (this.tracerProvider != null) {
            this.tracerProvider.forceFlush().join(5, TimeUnit.SECONDS);
        }
    }

    @PreDestroy
    public void shutdown() {
        if (this.tracerProvider != null) {
            this.tracerProvider.forceFlush().join(3, TimeUnit.SECONDS);
            this.tracerProvider.close();
        }
    }
}

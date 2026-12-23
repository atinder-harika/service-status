package com.atinder.service_status_backend.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import com.atinder.service_status_backend.dto.ServiceDTO;
import com.atinder.service_status_backend.model.MonitoredService;
import com.atinder.service_status_backend.repository.ServiceRepository;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.netty.channel.ChannelOption;
import lombok.extern.slf4j.Slf4j;
import reactor.netty.http.client.HttpClient;

@Slf4j
@Service
public class HealthCheckService {

    private static final Duration CHECK_TIMEOUT = Duration.ofSeconds(5);

    private final ServiceRepository serviceRepository;
    private final WebClient webClient;
    private final MeterRegistry meterRegistry;
    private final StatusSocket statusSocket;
    private final PushService pushService;
    private final Timer cycleTimer;
    private final AtomicInteger servicesUp = new AtomicInteger();
    private final AtomicInteger servicesDown = new AtomicInteger();
    private final Set<Long> failedOnce = new HashSet<>();
    // One virtual thread per check: a cycle takes as long as the slowest service, not the sum of all.
    private final ExecutorService checkExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public HealthCheckService(ServiceRepository serviceRepository, MeterRegistry meterRegistry, StatusSocket statusSocket,
                              PushService pushService) {
        this.serviceRepository = serviceRepository;
        this.meterRegistry = meterRegistry;
        this.statusSocket = statusSocket;
        this.pushService = pushService;
        // Timeouts at the socket level too, so a host that never answers can't hold a connection open.
        HttpClient httpClient = HttpClient.create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) CHECK_TIMEOUT.toMillis())
            .responseTimeout(CHECK_TIMEOUT);
        this.webClient = WebClient.builder()
            .clientConnector(new ReactorClientHttpConnector(httpClient))
            .build();
        this.cycleTimer = Timer.builder("service_status.check.cycle")
            .description("Time to check every monitored service once")
            .register(meterRegistry);
        meterRegistry.gauge("service_status.services", List.of(io.micrometer.core.instrument.Tag.of("status", "up")), servicesUp);
        meterRegistry.gauge("service_status.services", List.of(io.micrometer.core.instrument.Tag.of("status", "down")), servicesDown);
    }

    @Scheduled(fixedDelayString = "${monitor.check-interval-ms:30000}")
    public void checkAllServices() {
        try {
            List<MonitoredService> services = StreamSupport
                .stream(serviceRepository.findAll().spliterator(), false)
                .toList();
            Set<Long> wasDown = services.stream().filter(HealthCheckService::isDown)
                .map(MonitoredService::getId).collect(Collectors.toSet());
            cycleTimer.record(() -> runChecks(services));
            long up = services.stream().filter(s -> "Operational".equals(s.getCurrentStatus())).count();
            servicesUp.set((int) up);
            servicesDown.set(services.size() - (int) up);
            alertIfNewlyDown(services, wasDown);
        } catch (Exception e) {
            log.error("Health check cycle failed", e);
        }
    }

    /** Alerts once per outage, on its second failed check, so one slow answer doesn't wake anyone up. */
    private void alertIfNewlyDown(List<MonitoredService> services, Set<Long> wasDown) {
        boolean alert = false;
        for (MonitoredService service : services) {
            Long id = service.getId();
            if (!isDown(service)) failedOnce.remove(id);
            else if (!wasDown.contains(id)) failedOnce.add(id);
            else if (failedOnce.remove(id)) alert = true;
        }
        if (alert) pushService.alertEveryone();
    }

    private static boolean isDown(MonitoredService service) {
        return "Down".equals(service.getCurrentStatus());
    }

    private void runChecks(List<MonitoredService> services) {
        var futures = services.stream()
            .map(s -> checkExecutor.submit(() -> performHealthCheck(s)))
            .toList();
        for (var f : futures) {
            try {
                f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.error("Health check task failed", e);
            }
        }
    }

    private void performHealthCheck(MonitoredService service) {
        long start = System.nanoTime();
        try {
            webClient.get()
                .uri(service.getUrl())
                .retrieve()
                .toBodilessEntity()
                // Backstop only: one second past the socket timeouts, so they fire first. With equal
                // timeouts the two race, and the losing connect error gets logged as onErrorDropped.
                .timeout(CHECK_TIMEOUT.plusSeconds(1))
                .block();
            service.setCurrentStatus("Operational");
        } catch (Exception e) {
            service.setCurrentStatus("Down");
            log.debug("Health check failed for {}: {}", service.getName(), e.toString());
        }
        Duration took = Duration.ofNanos(System.nanoTime() - start);
        meterRegistry.timer("service_status.check", "service", service.getName(), "status", service.getCurrentStatus())
            .record(took);

        service.setResponseMs("Operational".equals(service.getCurrentStatus()) ? (int) took.toMillis() : null);
        service.setLastCheckedAt(OffsetDateTime.now());
        serviceRepository.save(service);
        statusSocket.send(ServiceDTO.from(service));

        log.info("Health check completed for {}: {}", service.getName(), service.getCurrentStatus());
    }
}

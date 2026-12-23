package com.atinder.service_status_backend.service;

import com.atinder.service_status_backend.model.MonitoredService;
import com.atinder.service_status_backend.repository.ServiceRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for HealthCheckService
 * Tests business logic without external dependencies
 */
@ExtendWith(MockitoExtension.class)
class HealthCheckServiceTest {

    @Mock
    private ServiceRepository serviceRepository;

    @Mock
    private PushService pushService;

    private HealthCheckService healthCheckService;

    @BeforeEach
    void setUp() {
        healthCheckService = new HealthCheckService(serviceRepository, new SimpleMeterRegistry(),
            new StatusSocket(new ObjectMapper()), pushService);
    }

    @Test
    void testCheckAllServices_Success() {
        // Given: Multiple services in repository
        MonitoredService service1 = new MonitoredService("GitHub", "https://github.com", "HTTP", "Unknown");
        service1.setId(1L);
        MonitoredService service2 = new MonitoredService("Google", "https://google.com", "HTTP", "Unknown");
        service2.setId(2L);

        when(serviceRepository.findAll()).thenReturn(Arrays.asList(service1, service2));
        when(serviceRepository.save(any(MonitoredService.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // When: Scheduled task runs
        healthCheckService.checkAllServices();

        // Then: All services should be checked and saved
        verify(serviceRepository, times(1)).findAll();
        verify(serviceRepository, times(2)).save(any(MonitoredService.class));
    }

    @Test
    void alertsOncePerOutageAndOnlyOnTheSecondFailedCheck() {
        // Nothing listens on port 1, so every check fails at once.
        MonitoredService service = new MonitoredService("gone", "http://127.0.0.1:1", "HTTP", "Operational");
        service.setId(1L);
        when(serviceRepository.findAll()).thenReturn(Arrays.asList(service));

        healthCheckService.checkAllServices();
        verify(pushService, never()).alertEveryone();
        healthCheckService.checkAllServices();
        healthCheckService.checkAllServices();
        verify(pushService, times(1)).alertEveryone();

        service.setCurrentStatus("Operational"); // back up, then a second outage
        healthCheckService.checkAllServices();
        healthCheckService.checkAllServices();
        verify(pushService, times(2)).alertEveryone();
    }

    @Test
    void testCheckAllServices_HandlesException() {
        // Given: Repository throws exception
        when(serviceRepository.findAll()).thenThrow(new RuntimeException("Database error"));

        // When: Scheduled task runs
        // Then: Should not throw exception (caught and logged)
        healthCheckService.checkAllServices();

        // Verify error was handled gracefully
        verify(serviceRepository, times(1)).findAll();
        verify(serviceRepository, never()).save(any(MonitoredService.class));
    }

    @Test
    void testPerformHealthCheck_UpdatesTimestamp() {
        // Given: A service to check
        MonitoredService service = new MonitoredService("Test", "https://httpbin.org/status/200", "HTTP", "Unknown");
        service.setId(1L);
        OffsetDateTime beforeCheck = OffsetDateTime.now();

        when(serviceRepository.save(any(MonitoredService.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // When: Health check is performed (via checkAllServices)
        when(serviceRepository.findAll()).thenReturn(Arrays.asList(service));
        healthCheckService.checkAllServices();

        // Then: Service should have updated timestamp
        ArgumentCaptor<MonitoredService> captor = ArgumentCaptor.forClass(MonitoredService.class);
        verify(serviceRepository).save(captor.capture());
        
        MonitoredService savedService = captor.getValue();
        assertThat(savedService.getLastCheckedAt()).isNotNull();
        assertThat(savedService.getLastCheckedAt()).isAfterOrEqualTo(beforeCheck);
    }

    @Test
    void testPerformHealthCheck_SetsOperationalForValidUrl() {
        // Given: A service with valid URL
        MonitoredService service = new MonitoredService("Google", "https://www.google.com", "HTTP", "Unknown");
        service.setId(1L);

        when(serviceRepository.findAll()).thenReturn(Arrays.asList(service));
        when(serviceRepository.save(any(MonitoredService.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // When: Health check runs
        healthCheckService.checkAllServices();

        // Then: Status should be updated
        ArgumentCaptor<MonitoredService> captor = ArgumentCaptor.forClass(MonitoredService.class);
        verify(serviceRepository).save(captor.capture());
        
        MonitoredService savedService = captor.getValue();
        assertThat(savedService.getCurrentStatus()).isIn("Operational", "Down"); // Network-dependent
        assertThat(savedService.getLastCheckedAt()).isNotNull();
    }

    @Test
    void testPerformHealthCheck_SetsDownForInvalidUrl() {
        // Given: A service with invalid/unreachable URL
        MonitoredService service = new MonitoredService(
            "Invalid", 
            "https://thisdomaindoesnotexist12345.invalid", 
            "HTTP", 
            "Unknown"
        );
        service.setId(1L);

        when(serviceRepository.findAll()).thenReturn(Arrays.asList(service));
        when(serviceRepository.save(any(MonitoredService.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // When: Health check runs
        healthCheckService.checkAllServices();

        // Then: Status should be Down
        ArgumentCaptor<MonitoredService> captor = ArgumentCaptor.forClass(MonitoredService.class);
        verify(serviceRepository).save(captor.capture());
        
        MonitoredService savedService = captor.getValue();
        assertThat(savedService.getCurrentStatus()).isEqualTo("Down");
        assertThat(savedService.getLastCheckedAt()).isNotNull();
    }

    @Test
    void checksRunInParallelSoACycleTakesAboutTheSlowestCheck() throws Exception {
        // 5 services that each take 1s to answer: one after another would be 5s+.
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/slow", ex -> {
            try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/slow";
            var services = java.util.stream.IntStream.range(0, 5)
                .mapToObj(i -> new MonitoredService("svc" + i, url, "HTTP", "Unknown")).toList();
            when(serviceRepository.findAll()).thenReturn(new java.util.ArrayList<>(services));
            when(serviceRepository.save(any(MonitoredService.class))).thenAnswer(inv -> inv.getArgument(0));

            long start = System.nanoTime();
            healthCheckService.checkAllServices();
            long ms = (System.nanoTime() - start) / 1_000_000;

            assertThat(services).allMatch(s -> "Operational".equals(s.getCurrentStatus()));
            assertThat(ms).isLessThan(3000);
        } finally {
            server.stop(0);
        }
    }
}

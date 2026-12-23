package com.atinder.service_status_backend.dto;

import com.atinder.service_status_backend.model.MonitoredService;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ServiceDTO {
    private Long id;
    private String name;
    private String url;
    private String checkType;
    private String currentStatus;
    private OffsetDateTime lastCheckedAt;
    private Integer responseMs;

    public static ServiceDTO from(MonitoredService s) {
        return new ServiceDTO(s.getId(), s.getName(), s.getUrl(), s.getCheckType(), s.getCurrentStatus(),
            s.getLastCheckedAt(), s.getResponseMs());
    }
}
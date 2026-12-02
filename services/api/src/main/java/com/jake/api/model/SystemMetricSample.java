package com.jake.api.model;

import java.time.Instant;

public class SystemMetricSample {
    private Instant timestamp; // serialized as ISO-8601 UTC, e.g. 2026-12-02T19:21:52.999Z
    private Double cpuTempCelsius;
    private Double cpuUsagePercent;
    private Double memoryUsagePercent;

    public SystemMetricSample() {
    }

    public SystemMetricSample(Instant timestamp, Double cpuTempCelsius, Double cpuUsagePercent, Double memoryUsagePercent) {
        this.timestamp = timestamp;
        this.cpuTempCelsius = cpuTempCelsius;
        this.cpuUsagePercent = cpuUsagePercent;
        this.memoryUsagePercent = memoryUsagePercent;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(Instant timestamp) {
        this.timestamp = timestamp;
    }

    public Double getCpuTempCelsius() {
        return cpuTempCelsius;
    }

    public void setCpuTempCelsius(Double cpuTempCelsius) {
        this.cpuTempCelsius = cpuTempCelsius;
    }

    public Double getCpuUsagePercent() {
        return cpuUsagePercent;
    }

    public void setCpuUsagePercent(Double cpuUsagePercent) {
        this.cpuUsagePercent = cpuUsagePercent;
    }

    public Double getMemoryUsagePercent() {
        return memoryUsagePercent;
    }

    public void setMemoryUsagePercent(Double memoryUsagePercent) {
        this.memoryUsagePercent = memoryUsagePercent;
    }
}

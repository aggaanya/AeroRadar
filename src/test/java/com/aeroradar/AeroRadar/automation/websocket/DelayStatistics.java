package com.aeroradar.AeroRadar.automation.websocket;

public record DelayStatistics(int highWaterMark, long cancelled, long overflows) {}

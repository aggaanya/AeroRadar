export const PALETTE = Object.freeze({
    LOADING: "#9CA3AF", ACTIVE: "#37E58A", STALE: "#F5CF45", ERROR: "#FB5C66",
    background: "#101821", grid: "#283848", rings: "#304E42", labels: "#D8E3EF"
});

export const CLIENT_POLICY = Object.freeze({
    staleMillis: 12_000,
    loadingQueueCapacity: 64,
    diagnosticCapacity: 80,
    reconnectStartMillis: 250,
    reconnectMaxMillis: 4_000,
    reconnectAttempts: 8
});

export async function loadConfiguration(signal) {
    const response = await fetch("/api/radar/config", {signal, credentials: "same-origin"});
    if (!response.ok) {
        throw new Error("Radar configuration is unavailable");
    }
    return response.json();
}

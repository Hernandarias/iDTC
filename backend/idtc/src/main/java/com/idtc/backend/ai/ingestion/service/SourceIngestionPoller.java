package com.idtc.backend.ai.ingestion.service;

import com.idtc.backend.ai.catalog.port.ControlledSourceCatalog;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

public class SourceIngestionPoller {

    private final ControlledSourceCatalog catalog;
    private final SourceIngestionService ingestionService;
    private final ThreadPoolTaskExecutor executor;
    private final int concurrency;
    private final long leaseSeconds;
    private final int maxAttempts;
    private final AtomicBoolean polling = new AtomicBoolean();

    public SourceIngestionPoller(
        ControlledSourceCatalog catalog,
        SourceIngestionService ingestionService,
        ThreadPoolTaskExecutor executor,
        int concurrency,
        long leaseSeconds,
        int maxAttempts
    ) {
        if (concurrency <= 0 || leaseSeconds <= 0 || maxAttempts <= 0) {
            throw new IllegalArgumentException("La configuracion del ejecutor de ingesta es invalida");
        }
        this.catalog = catalog;
        this.ingestionService = ingestionService;
        this.executor = executor;
        this.concurrency = concurrency;
        this.leaseSeconds = leaseSeconds;
        this.maxAttempts = maxAttempts;
    }

    @Scheduled(fixedDelayString = "${app.ai.ingestion.poll-delay-ms}")
    public void poll() {
        if (!polling.compareAndSet(false, true)) {
            return;
        }
        try {
            int availableSlots = Math.max(0, concurrency - executor.getActiveCount());
            for (int slot = 0; slot < availableSlots; slot++) {
                Instant now = Instant.now();
                var ingestion = catalog.claimNextIngestion(now, now.plusSeconds(leaseSeconds), maxAttempts);
                if (ingestion.isEmpty()) {
                    return;
                }
                try {
                    executor.execute(() -> ingestionService.ingest(ingestion.orElseThrow()));
                } catch (TaskRejectedException exception) {
                    Instant nextAttemptAt;
                    if (ingestion.orElseThrow().job().attemptCount() < maxAttempts) {
                        nextAttemptAt = now.plusSeconds(1);
                    } else {
                        nextAttemptAt = null;
                    }
                    catalog.failRevision(
                        ingestion.orElseThrow().revision().id(),
                        ingestion.orElseThrow().job().claimToken(),
                        "La ingesta no pudo programarse",
                        nextAttemptAt
                    );
                    return;
                }
            }
        } finally {
            polling.set(false);
        }
    }
}

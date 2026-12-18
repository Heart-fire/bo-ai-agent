package io.github.heartfire.policytong.policy.ingestion;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 按批次领取任务，限制同时处理的数量。 */
public final class ManifestValidationWorker {
    private final IngestTaskRepository repository;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Duration lease;
    private final Duration retryDelay;

    public ManifestValidationWorker(IngestTaskRepository repository) {
        this(repository, Duration.ofMinutes(2), Duration.ofSeconds(30));
    }

    ManifestValidationWorker(IngestTaskRepository repository, Duration lease, Duration retryDelay) {
        if (lease.toMillis() < 30 || retryDelay.isNegative()) {
            throw new IllegalArgumentException("租约至少为 30 毫秒，重试间隔不能为负数");
        }
        this.repository = repository;
        this.lease = lease;
        this.retryDelay = retryDelay;
    }

    public record RunSummary(int claimed, int committed, int leaseLost) { }

    public RunSummary runAvailable(int maxTasks, int concurrency) throws SQLException, InterruptedException {
        if (maxTasks < 1 || maxTasks > 10_000 || concurrency < 1 || concurrency > 4) {
            throw new IllegalArgumentException("批次任务数为 1 至 10000，并发数为 1 至 4");
        }
        int claimed = 0, committed = 0;
        try (var executor = new ThreadPoolExecutor(concurrency, concurrency, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(concurrency), new ThreadPoolExecutor.AbortPolicy());
             var heartbeat = Executors.newScheduledThreadPool(concurrency)) {
            while (claimed < maxTasks) {
                List<Future<Boolean>> wave = new ArrayList<>();
                // 有空闲工作位才领取任务。
                for (int i = 0; i < concurrency && claimed < maxTasks; i++) {
                    var task = repository.claim(IngestTaskRepository.TASK_VALIDATE_MANIFEST, lease);
                    if (task.isEmpty()) {
                        break;
                    }
                    claimed++;
                    wave.add(executor.submit(() -> process(task.orElseThrow(), heartbeat)));
                }
                if (wave.isEmpty()) {
                    break;
                }
                for (Future<Boolean> future : wave) {
                    try {
                        if (future.get()) {
                            committed++;
                        }
                    } catch (ExecutionException e) {
                        if (e.getCause() instanceof SQLException sql) {
                            throw sql;
                        }
                        throw new IllegalStateException("任务执行失败，租约到期后可恢复", e.getCause());
                    }
                }
            }
        }
        return new RunSummary(claimed, committed, claimed - committed);
    }

    private boolean process(IngestTask task, ScheduledExecutorService heartbeat) throws SQLException {
        AtomicBoolean leaseLost = new AtomicBoolean(false);
        long heartbeatMillis = Math.max(1, lease.toMillis() / 3);
        var renewal = heartbeat.scheduleWithFixedDelay(() -> {
            try {
                if (!repository.renew(task, lease)) {
                    leaseLost.set(true);
                }
            } catch (SQLException e) {
                // 无法确认租约时停止提交，等待过期后重试。
                leaseLost.set(true);
            }
        }, heartbeatMillis, heartbeatMillis, TimeUnit.MILLISECONDS);
        try {
            ManifestValidationInput input;
            try {
                input = mapper.readValue(task.payload(), ManifestValidationInput.class);
            } catch (JsonProcessingException e) {
                return repository.finish(task, "REJECTED", null, "INVALID_TASK_PAYLOAD");
            }
            if (input == null || !ManifestValidationInput.RECIPE.equals(input.recipeVersion())
                    || input.datasetRoot() == null || input.manifestPath() == null) {
                return repository.finish(task, "REJECTED", null, "INVALID_TASK_PAYLOAD");
            }
            try {
                if (!input.matchesCurrentManifest()) {
                    return repository.finish(task, "REJECTED", null, "MANIFEST_CHANGED");
                }
                var report = new CorpusManifestValidator().validate(Path.of(input.datasetRoot()), Path.of(input.manifestPath()));
                if (!input.matchesCurrentManifest()) {
                    return repository.finish(task, "REJECTED", null, "MANIFEST_CHANGED");
                }
                if (leaseLost.get()) {
                    return false;
                }
                return repository.finish(task, report.valid() ? "SUCCEEDED" : "REJECTED",
                        mapper.writeValueAsString(report), report.valid() ? null : "CORPUS_VALIDATION_FAILED");
            } catch (IOException e) {
                return !leaseLost.get() && repository.retry(task, retryDelay, "INPUT_IO_ERROR");
            } catch (IllegalArgumentException e) {
                return !leaseLost.get() && repository.finish(task, "REJECTED", null, "INVALID_TASK_PAYLOAD");
            }
        } finally {
            renewal.cancel(false);
        }
    }
}

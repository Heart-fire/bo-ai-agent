package io.github.heartfire.policytong.policy.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.heartfire.policytong.policy.document.AttachmentCorpusRepository;
import io.github.heartfire.policytong.policy.document.CorpusFiles;
import io.github.heartfire.policytong.policy.document.ObjectStore;
import io.github.heartfire.policytong.policy.document.ObjectStores;
import io.github.heartfire.policytong.policy.document.PolicyCorpusRepository;
import io.github.heartfire.policytong.policy.parsing.AttachmentMarkdown;
import io.github.heartfire.policytong.policy.parsing.AttachmentParseException;
import io.github.heartfire.policytong.policy.parsing.AttachmentParser;
import io.github.heartfire.policytong.policy.parsing.AttachmentParserRegistry;
import io.github.heartfire.policytong.policy.parsing.DocAttachmentParser;
import io.github.heartfire.policytong.policy.parsing.DocxAttachmentParser;
import io.github.heartfire.policytong.policy.parsing.ExcelAttachmentParser;
import io.github.heartfire.policytong.policy.parsing.ImagePreprocessor;
import io.github.heartfire.policytong.policy.parsing.MineruClient;
import io.github.heartfire.policytong.policy.parsing.MineruRateLimiter;
import io.github.heartfire.policytong.policy.parsing.MineruResultParser;
import io.github.heartfire.policytong.policy.parsing.ParsedAttachment;
import io.github.heartfire.policytong.policy.parsing.PdfAttachmentParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 附件解析 Worker：按任务类型领取，租约心跳续期，解析在事务外，
 * 发布/终态在短事务内校验租约与原件哈希后提交。
 * 扫描/混合 PDF 在配置 MinerU 时整份交外部解析，批次号先持久化再上传以便断点续跑。
 */
public final class AttachmentParseWorker {
    /** 解析服务仅做 parse-only，不持有向量模型；保留接口签名兼容原发布逻辑。 */
    @FunctionalInterface
    public interface Encoder {
        List<float[]> encode(List<String> texts);
    }

    public record Publisher(PolicyCorpusRepository.Profile profile, Encoder encoder) {
        public Publisher {
            if ((profile == null) != (encoder == null)) {
                throw new IllegalArgumentException("索引发布需要同时配置 profile 与 encoder");
            }
        }

        String scope() {
            return profile == null ? "parse-only" : profile.id();
        }
    }

    public record MineruSupport(MineruClient client, Duration pollInterval, Duration pollTimeout) {
        public MineruSupport {
            if (client == null) {
                throw new IllegalArgumentException("MinerU 客户端不能为空");
            }
            if (pollInterval == null || pollInterval.toMillis() < 1
                    || pollTimeout == null || pollTimeout.toMillis() < 1) {
                throw new IllegalArgumentException("MinerU 轮询间隔与超时必须大于 0");
            }
        }
    }

    public record Summary(int claimed, int indexed, int parsed, int needsExternalParse, int rejected, int notCommitted) { }

    private enum TaskResult { INDEXED, PARSED, NEEDS_EXTERNAL_PARSE, REJECTED, NOT_COMMITTED }

    /** MinerU 可整份解析的附件类型；本地解析失败/旧 .doc 含表格时回落外部解析。 */
    private static final java.util.Set<String> MINERU_MIME_TYPES = java.util.Set.of(
            "application/pdf", "application/x-pdf",
            "application/msword", "application/vnd.ms-word",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    /** 正文图片走 MinerU OCR（WebP 先转 JPEG）；未配置 Token 时保持 NEEDS_EXTERNAL_PARSE。 */
    private static final java.util.Set<String> MINERU_IMAGE_MIME_TYPES = java.util.Set.of(
            "image/png", "image/jpeg", "image/jpg", "image/webp");

    private record Resolved(ParsedAttachment parsed, TaskResult terminal, String mineruBatchId, String mineruFileName) { }

    private final IngestTaskRepository tasks;
    private final AttachmentCorpusRepository attachments;
    private final AttachmentParserRegistry registry;
    private final Publisher publisher;
    private final MineruSupport mineru;
    private final MineruRateLimiter mineruRateLimiter;
    private final MineruResultParser mineruResultParser = new MineruResultParser();
    private final Duration lease;
    private final Duration retryDelay;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, ObjectStore> stores = new ConcurrentHashMap<>();

    public AttachmentParseWorker(IngestTaskRepository tasks, AttachmentCorpusRepository attachments, Publisher publisher) {
        this(tasks, attachments, publisher, null, Duration.ofMinutes(2), Duration.ofSeconds(15));
    }

    public AttachmentParseWorker(IngestTaskRepository tasks, AttachmentCorpusRepository attachments,
                                 Publisher publisher, MineruSupport mineru) {
        this(tasks, attachments, publisher, mineru, Duration.ofMinutes(2), Duration.ofSeconds(15));
    }

    AttachmentParseWorker(IngestTaskRepository tasks, AttachmentCorpusRepository attachments, Publisher publisher,
                          Duration lease, Duration retryDelay) {
        this(tasks, attachments, publisher, null, lease, retryDelay);
    }

    AttachmentParseWorker(IngestTaskRepository tasks, AttachmentCorpusRepository attachments, Publisher publisher,
                          MineruSupport mineru, Duration lease, Duration retryDelay) {
        if (lease.toMillis() < 30 || retryDelay.isNegative()) {
            throw new IllegalArgumentException("租约至少为 30 毫秒，重试间隔不能为负数");
        }
        this.tasks = tasks;
        this.attachments = attachments;
        this.publisher = publisher == null ? new Publisher(null, null) : publisher;
        this.mineru = mineru;
        this.mineruRateLimiter = mineru == null ? null : new MineruRateLimiter();
        this.lease = lease;
        this.retryDelay = retryDelay;
        this.registry = new AttachmentParserRegistry(List.of(
                new PdfAttachmentParser(), new DocxAttachmentParser(), new DocAttachmentParser(), new ExcelAttachmentParser()));
    }

    public Summary runAvailable(int maxTasks, int concurrency) throws SQLException, InterruptedException {
        if (maxTasks < 1 || maxTasks > 10_000 || concurrency < 1 || concurrency > 8) {
            throw new IllegalArgumentException("附件任务数为 1 至 10000，并发数为 1 至 8");
        }
        int claimed = 0;
        var results = new int[TaskResult.values().length];
        try (var executor = new ThreadPoolExecutor(concurrency, concurrency, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(concurrency), new ThreadPoolExecutor.AbortPolicy());
             var heartbeat = Executors.newScheduledThreadPool(concurrency)) {
            while (claimed < maxTasks) {
                List<Future<TaskResult>> wave = new ArrayList<>();
                for (int i = 0; i < concurrency && claimed < maxTasks; i++) {
                    var task = tasks.claim(IngestTaskRepository.TASK_PARSE_ATTACHMENT, lease);
                    if (task.isEmpty()) {
                        break;
                    }
                    claimed++;
                    wave.add(executor.submit(() -> process(task.orElseThrow(), heartbeat)));
                }
                if (wave.isEmpty()) {
                    break;
                }
                for (Future<TaskResult> future : wave) {
                    try {
                        results[future.get().ordinal()]++;
                    } catch (ExecutionException e) {
                        if (e.getCause() instanceof SQLException sql) {
                            throw sql;
                        }
                        throw new IllegalStateException("附件任务执行异常，租约到期后可恢复", e.getCause());
                    }
                }
            }
        }
        return new Summary(claimed, results[TaskResult.INDEXED.ordinal()], results[TaskResult.PARSED.ordinal()],
                results[TaskResult.NEEDS_EXTERNAL_PARSE.ordinal()], results[TaskResult.REJECTED.ordinal()],
                results[TaskResult.NOT_COMMITTED.ordinal()]);
    }

    private TaskResult process(IngestTask task, ScheduledExecutorService heartbeat) throws SQLException {
        AtomicBoolean leaseLost = new AtomicBoolean(false);
        long heartbeatMillis = Math.max(1, lease.toMillis() / 3);
        var renewal = heartbeat.scheduleWithFixedDelay(() -> {
            try {
                if (!tasks.renew(task, lease)) {
                    leaseLost.set(true);
                }
            } catch (SQLException e) {
                leaseLost.set(true);
            }
        }, heartbeatMillis, heartbeatMillis, TimeUnit.MILLISECONDS);
        AttachmentCorpusRepository.AttachmentRecord record = null;
        try {
            AttachmentTaskInput input;
            try {
                input = mapper.readValue(task.payload(), AttachmentTaskInput.class);
            } catch (IOException e) {
                return finishSimple(task, "REJECTED", "INVALID_TASK_PAYLOAD");
            }
            if (input == null || !AttachmentTaskInput.RECIPE.equals(input.recipeVersion()) || input.attachmentId() == null) {
                return finishSimple(task, "REJECTED", "INVALID_TASK_PAYLOAD");
            }
            if (!publisher.scope().equals(input.normalizedProfileId())) {
                return finishSimple(task, "REJECTED", "PROFILE_MISMATCH");
            }
            var found = attachments.find(input.attachmentId());
            if (found.isEmpty()) {
                return finishSimple(task, "REJECTED", "ATTACHMENT_NOT_FOUND");
            }
            record = found.orElseThrow();
            ObjectStore store = storeFor(record.datasetRoot());
            byte[] bytes = store.get(record.rawPath());
            if (!CorpusFiles.hash(bytes).equalsIgnoreCase(record.rawSha256())) {
                return outcome(attachments.recordOutcome(task, record, "REJECTED", record.mimeType(), null,
                        metadataJson(Map.of(), null, null, null), "原件哈希与清单不一致", "REJECTED", "RAW_SHA_MISMATCH"),
                        TaskResult.REJECTED);
            }
            String fileName = fileName(record.attachmentUrl(), record.rawPath());
            String mime = registry.detectMime(bytes, fileName, record.contentType());
            AttachmentParser parser = null;
            try {
                parser = registry.parserFor(mime);
            } catch (AttachmentParseException e) {
                if (!(mineru != null && MINERU_IMAGE_MIME_TYPES.contains(mime))) {
                    Map<String, Object> meta = new LinkedHashMap<>();
                    meta.put("mimeType", mime == null ? "" : mime);
                    meta.put("reason", e.getMessage());
                    return outcome(attachments.recordOutcome(task, record, "NEEDS_EXTERNAL_PARSE", mime, null,
                            metadataJson(meta, null, null, null), e.getMessage(), "SUCCEEDED", "UNSUPPORTED_MIME"),
                            TaskResult.NEEDS_EXTERNAL_PARSE);
                }
            }
            if (leaseLost.get()) {
                return TaskResult.NOT_COMMITTED;
            }
            Resolved resolved = resolveParsed(task, record, bytes, fileName, mime, parser, leaseLost);
            if (resolved.terminal() != null) {
                return resolved.terminal();
            }
            ParsedAttachment parsed = resolved.parsed();
            // 全文 Markdown 按内容寻址写入对象存储，供人工验收和审计；写入失败按基础设施错误重试。
            String markdown = AttachmentMarkdown.render(parsed);
            byte[] markdownBytes = markdown.getBytes(StandardCharsets.UTF_8);
            String markdownSha = CorpusFiles.hash(markdownBytes);
            String markdownKey = "parsed/attachments/" + record.rawSha256() + "/" + parsed.recipe() + "/doc.md";
            store.put(markdownKey, markdownBytes, "text/markdown");
            Map<String, Object> meta = new LinkedHashMap<>(parsed.metadata());
            meta.put("mimeType", mime);
            meta.put("recipe", parsed.recipe());
            meta.put("markdownKey", markdownKey);
            meta.put("markdownSha256", markdownSha);
            if (resolved.mineruBatchId() != null) {
                meta.put("mineruBatchId", resolved.mineruBatchId());
                meta.put("mineruFileName", resolved.mineruFileName());
            }
            String metadataJson = metadataJson(meta, markdownKey, markdownSha, parsed.recipe());
            if (leaseLost.get()) {
                return TaskResult.NOT_COMMITTED;
            }
            if (publisher.profile() == null) {
                return outcome(attachments.parseOnly(task, record, parsed, metadataJson, markdownKey, markdownSha),
                        TaskResult.PARSED);
            }
            List<float[]> vectors;
            try {
                vectors = publisher.encoder().encode(parsed.blocks().stream()
                        .map(block -> PolicyCorpusRepository.embeddingText(parsed.title(), block.text())).toList());
            } catch (RuntimeException e) {
                boolean ok = !leaseLost.get() && attachments.retryOrFail(task, retryDelay, "EMBEDDING_ERROR", record);
                return ok ? TaskResult.NOT_COMMITTED : TaskResult.NOT_COMMITTED;
            }
            if (vectors == null || vectors.size() != parsed.blocks().size()) {
                boolean ok = !leaseLost.get() && attachments.retryOrFail(task, retryDelay, "EMBEDDING_COUNT_MISMATCH", record);
                return TaskResult.NOT_COMMITTED;
            }
            if (leaseLost.get()) {
                return TaskResult.NOT_COMMITTED;
            }
            return outcome(attachments.publish(task, record, publisher.profile(), parsed, vectors,
                    metadataJson, markdownKey, markdownSha), TaskResult.INDEXED);
        } catch (IOException e) {
            if (!leaseLost.get() && record != null) {
                attachments.retryOrFail(task, retryDelay, "IO_ERROR", record);
            }
            return TaskResult.NOT_COMMITTED;
        } catch (RuntimeException e) {
            if (!leaseLost.get() && record != null) {
                attachments.retryOrFail(task, retryDelay, "UNEXPECTED_ERROR", record);
            }
            return TaskResult.NOT_COMMITTED;
        } finally {
            renewal.cancel(false);
        }
    }

    /**
     * 解析路由：本地优先；扫描/混合 PDF 整份交 MinerU；Office 本地解析失败（非加密）或旧 .doc 含表格时
     * 在配置 MinerU 的情况下整份回落外部解析；已有 batch_id 则续跑。
     */
    private Resolved resolveParsed(IngestTask task, AttachmentCorpusRepository.AttachmentRecord record,
                                   byte[] bytes, String fileName, String mime, AttachmentParser parser,
                                   AtomicBoolean leaseLost) throws SQLException, IOException {
        boolean pdf = "application/pdf".equals(mime) || "application/x-pdf".equals(mime);
        if (mineru != null && MINERU_IMAGE_MIME_TYPES.contains(mime)) {
            String savedBatch = metadataField(record.metadata(), "mineruBatchId");
            if (savedBatch != null) {
                String savedName = metadataField(record.metadata(), "mineruFileName");
                return awaitMineru(task, record, bytes, fileName, mime, uploadMimeFor(mime), savedBatch,
                        savedName == null ? safeMineruName(fileName, uploadMimeFor(mime), record.rawSha256()) : savedName,
                        leaseLost);
            }
            ImagePreprocessor.Prepared prepared;
            try {
                prepared = ImagePreprocessor.prepareForMineru(bytes, mime);
            } catch (AttachmentParseException e) {
                return new Resolved(null, handleParseError(task, record, mime, mineruRecipe(mime), e), null, null);
            }
            return awaitMineru(task, record, prepared.bytes(), fileName, mime, prepared.mimeType(),
                    null, null, leaseLost);
        }
        boolean mineruCandidate = mineru != null && MINERU_MIME_TYPES.contains(mime);
        if (mineruCandidate) {
            String savedBatch = metadataField(record.metadata(), "mineruBatchId");
            if (savedBatch != null) {
                String savedName = metadataField(record.metadata(), "mineruFileName");
                return awaitMineru(task, record, bytes, fileName, mime, mime, savedBatch,
                        savedName == null ? safeMineruName(fileName, mime, record.rawSha256()) : savedName, leaseLost);
            }
            if (parser instanceof PdfAttachmentParser && pdf) {
                try {
                    return new Resolved(parser.parse(bytes, fileName), null, null, null);
                } catch (AttachmentParseException e) {
                    if (isEncrypted(e)) {
                        return new Resolved(null, handleParseError(task, record, mime, parser.recipe(), e), null, null);
                    }
                    return awaitMineru(task, record, bytes, fileName, mime, mime, null, null, leaseLost);
                }
            }
            try {
                ParsedAttachment local = parser.parse(bytes, fileName);
                if (isLegacyDocWithTables(mime, local)) {
                    return awaitMineru(task, record, bytes, fileName, mime, mime, null, null, leaseLost);
                }
                return new Resolved(local, null, null, null);
            } catch (AttachmentParseException e) {
                if (isEncrypted(e)) {
                    return new Resolved(null, handleParseError(task, record, mime, parser.recipe(), e), null, null);
                }
                return awaitMineru(task, record, bytes, fileName, mime, mime, null, null, leaseLost);
            }
        }
        try {
            return new Resolved(parser.parse(bytes, fileName), null, null, null);
        } catch (AttachmentParseException e) {
            return new Resolved(null, handleParseError(task, record, mime, parser.recipe(), e), null, null);
        }
    }

    private static boolean isEncrypted(AttachmentParseException e) {
        return e.getMessage() != null && e.getMessage().contains("加密");
    }

    private static boolean isLegacyDocWithTables(String mime, ParsedAttachment local) {
        if (!("application/msword".equals(mime) || "application/vnd.ms-word".equals(mime))) {
            return false;
        }
        Object count = local.metadata().get("tableParagraphs");
        return count instanceof Number number && number.intValue() > 0;
    }

    private TaskResult handleParseError(IngestTask task, AttachmentCorpusRepository.AttachmentRecord record,
                                        String mime, String recipe, AttachmentParseException e)
            throws SQLException, IOException {
        Map<String, Object> meta = new LinkedHashMap<>(e.metadata());
        meta.put("mimeType", mime);
        meta.put("recipe", recipe);
        if (e.kind() == AttachmentParseException.Kind.NEEDS_EXTERNAL_PARSE) {
            return outcome(attachments.recordOutcome(task, record, "NEEDS_EXTERNAL_PARSE", mime, recipe,
                    metadataJson(meta, null, null, null), e.getMessage(), "SUCCEEDED", "NEEDS_EXTERNAL_PARSE"),
                    TaskResult.NEEDS_EXTERNAL_PARSE);
        }
        String attachmentStatus = e.kind() == AttachmentParseException.Kind.REJECTED ? "REJECTED" : "NEEDS_EXTERNAL_PARSE";
        String taskStatus = e.kind() == AttachmentParseException.Kind.REJECTED ? "REJECTED" : "SUCCEEDED";
        String errorCode = e.kind() == AttachmentParseException.Kind.REJECTED ? "DOCUMENT_REJECTED" : "UNSUPPORTED_MIME";
        return outcome(attachments.recordOutcome(task, record, attachmentStatus, mime, recipe,
                metadataJson(meta, null, null, null), e.getMessage(), taskStatus, errorCode),
                attachmentStatus.equals("REJECTED") ? TaskResult.REJECTED : TaskResult.NEEDS_EXTERNAL_PARSE);
    }

    /**
     * MinerU 整份解析：先持久化 batch_id 再上传；轮询在 Worker 线程内进行但持续续租；
     * 超时/瞬时失败返回重试，下次领取优先按已保存的 batch_id 续查而不重复提交。
     */
    private Resolved awaitMineru(IngestTask task, AttachmentCorpusRepository.AttachmentRecord record,
                                 byte[] bytes, String originalFileName, String mime, String uploadMime,
                                 String existingBatchId, String existingFileName, AtomicBoolean leaseLost)
            throws SQLException, IOException {
        String batchId = existingBatchId;
        String uploadName = existingFileName;
        String dataId = record.id().toString().replace("-", "");
        if (batchId == null) {
            uploadName = safeMineruName(originalFileName, uploadMime, record.rawSha256());
            MineruClient.UploadTicket ticket;
            try {
                mineruRateLimiter.acquireSubmit();
                ticket = mineru.client().requestUpload(uploadName, dataId);
            } catch (InterruptedException e) {
                return interrupted(task, record, leaseLost);
            } catch (IllegalStateException e) {
                if (!leaseLost.get()) {
                    attachments.retryOrFail(task, Duration.ofHours(1), "MINERU_DAILY_LIMIT", record);
                }
                return new Resolved(null, TaskResult.NOT_COMMITTED, null, null);
            }
            if (!attachments.recordMineruBatch(task, record, ticket.batchId(), uploadName)) {
                return new Resolved(null, TaskResult.NOT_COMMITTED, null, null);
            }
            try {
                mineru.client().upload(ticket, bytes);
            } catch (IOException e) {
                attachments.clearMineruBatch(task, record);
                throw e;
            } catch (InterruptedException e) {
                attachments.clearMineruBatch(task, record);
                return interrupted(task, record, leaseLost);
            }
            batchId = ticket.batchId();
        }
        long deadlineNanos = System.nanoTime() + mineru.pollTimeout().toNanos();
        while (true) {
            if (leaseLost.get()) {
                return new Resolved(null, TaskResult.NOT_COMMITTED, null, null);
            }
            List<MineruClient.ParseStatus> statuses;
            try {
                mineruRateLimiter.acquirePoll();
                statuses = mineru.client().poll(batchId);
            } catch (InterruptedException e) {
                return interrupted(task, record, leaseLost);
            }
            MineruClient.ParseStatus status = selectStatus(statuses, dataId, uploadName);
            if (status == null) {
                attachments.clearMineruBatch(task, record);
                throw new IOException("解析服务未返回任务状态");
            }
            String state = status.state();
            if ("done".equals(state)) {
                if (status.resultZip() == null) {
                    throw new IOException("解析服务未返回结果地址");
                }
                byte[] zip;
                try {
                    zip = mineru.client().downloadResult(status.resultZip());
                } catch (InterruptedException e) {
                    return interrupted(task, record, leaseLost);
                }
                ParsedAttachment parsed;
                String recipe = mineruRecipe(mime);
                try {
                    parsed = mineruResultParser.parse(zip, originalFileName, mime);
                } catch (AttachmentParseException e) {
                    Map<String, Object> meta = new LinkedHashMap<>(e.metadata());
                    meta.put("mimeType", mime);
                    meta.put("recipe", recipe);
                    meta.put("mineruBatchId", batchId);
                    meta.put("mineruFileName", uploadName);
                    TaskResult result = outcome(attachments.recordOutcome(task, record, "REJECTED", mime,
                            recipe, metadataJson(meta, null, null, recipe),
                            e.getMessage(), "REJECTED", "MINERU_RESULT_INVALID"), TaskResult.REJECTED);
                    return new Resolved(null, result, null, null);
                }
                return new Resolved(parsed, null, batchId, uploadName);
            }
            if ("failed".equals(state)) {
                attachments.clearMineruBatch(task, record);
                if (!leaseLost.get()) {
                    attachments.retryOrFail(task, retryDelay, "MINERU_FAILED", record);
                }
                return new Resolved(null, TaskResult.NOT_COMMITTED, null, null);
            }
            // waiting-file / pending / running / converting
            long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0) {
                if (!leaseLost.get()) {
                    attachments.retryOrFail(task, retryDelay, "MINERU_TIMEOUT", record);
                }
                return new Resolved(null, TaskResult.NOT_COMMITTED, null, null);
            }
            long sleepMillis = Math.max(1, Math.min(mineru.pollInterval().toMillis(), remainingNanos / 1_000_000));
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException e) {
                return interrupted(task, record, leaseLost);
            }
        }
    }

    private Resolved interrupted(IngestTask task, AttachmentCorpusRepository.AttachmentRecord record,
                                AtomicBoolean leaseLost) throws SQLException {
        Thread.currentThread().interrupt();
        if (!leaseLost.get()) {
            attachments.retryOrFail(task, retryDelay, "MINERU_INTERRUPTED", record);
        }
        return new Resolved(null, TaskResult.NOT_COMMITTED, null, null);
    }

    private static MineruClient.ParseStatus selectStatus(List<MineruClient.ParseStatus> statuses, String dataId, String fileName) {
        MineruClient.ParseStatus byName = null;
        for (MineruClient.ParseStatus status : statuses) {
            if (dataId != null && dataId.equals(status.dataId())) {
                return status;
            }
            if (byName == null && fileName != null && fileName.equals(status.fileName())) {
                byName = status;
            }
        }
        if (byName != null) {
            return byName;
        }
        return statuses.isEmpty() ? null : statuses.get(0);
    }

    private static String mineruRecipe(String mime) {
        return mime != null && mime.contains("pdf") ? MineruResultParser.RECIPE : "mineru-vlm-v1";
    }

    private static String uploadMimeFor(String mime) {
        if ("image/webp".equals(mime)) {
            return "image/jpeg";
        }
        if ("image/jpg".equals(mime)) {
            return "image/jpeg";
        }
        return mime;
    }

    private static String safeMineruName(String fileName, String mime, String rawSha256) {
        String extension = switch (mime == null ? "" : mime) {
            case "application/msword", "application/vnd.ms-word" -> "doc";
            case "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx";
            case "application/vnd.ms-excel" -> "xls";
            case "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx";
            case "image/png" -> "png";
            case "image/jpeg", "image/jpg" -> "jpg";
            default -> "pdf";
        };
        String name = fileName == null ? "" : fileName.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\p{Cntrl}/\\\\]", "_").strip();
        if (name.isBlank()) {
            String suffix = rawSha256 == null ? "unknown" : rawSha256.substring(0, Math.min(12, rawSha256.length()));
            name = "attachment-" + suffix;
        }
        if (!name.toLowerCase(Locale.ROOT).endsWith("." + extension)) {
            int dot = name.lastIndexOf('.');
            if (dot > 0 && name.length() - dot <= 6) {
                name = name.substring(0, dot);
            }
            name = name + "." + extension;
        }
        int maxBase = 180 - extension.length() - 1;
        if (name.length() > 180) {
            name = name.substring(0, maxBase) + "." + extension;
        }
        return name;
    }

    private static String metadataField(String metadataJson, String field) {
        if (metadataJson == null || metadataJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = CorpusFiles.JSON.readTree(metadataJson).path(field);
            return node.isTextual() && !node.asText().isBlank() ? node.asText() : null;
        } catch (IOException e) {
            return null;
        }
    }

    private TaskResult finishSimple(IngestTask task, String status, String errorCode) throws SQLException {
        return tasks.finish(task, status, null, errorCode) ? TaskResult.REJECTED : TaskResult.NOT_COMMITTED;
    }

    private static TaskResult outcome(AttachmentCorpusRepository.FinalizeOutcome result, TaskResult committed) {
        if (result == AttachmentCorpusRepository.FinalizeOutcome.LEASE_LOST
                || result == AttachmentCorpusRepository.FinalizeOutcome.ATTACHMENT_CHANGED) {
            return TaskResult.NOT_COMMITTED;
        }
        return committed;
    }

    private ObjectStore storeFor(String location) throws IOException {
        ObjectStore existing = stores.get(location);
        if (existing != null) {
            return existing;
        }
        ObjectStore created = ObjectStores.fromLocation(location);
        ObjectStore raced = stores.putIfAbsent(location, created);
        return raced == null ? created : raced;
    }

    private static String fileName(String url, String fallback) {
        String clean = url == null ? "" : url.replaceAll("[?#].*$", "");
        int slash = clean.lastIndexOf('/');
        String name = slash >= 0 ? clean.substring(slash + 1) : clean;
        if (name.isBlank()) {
            String raw = fallback == null ? "" : fallback;
            int rawSlash = raw.lastIndexOf('/');
            name = rawSlash >= 0 ? raw.substring(rawSlash + 1) : raw;
        }
        return name;
    }

    private static String metadataJson(Map<String, Object> metadata, String markdownKey,
                                       String markdownSha, String recipe) {
        Map<String, Object> value = new LinkedHashMap<>(metadata == null ? Map.of() : metadata);
        if (markdownKey != null) {
            value.put("markdownKey", markdownKey);
        }
        if (markdownSha != null) {
            value.put("markdownSha256", markdownSha);
        }
        if (recipe != null) {
            value.put("recipe", recipe);
        }
        try {
            return CorpusFiles.JSON.writeValueAsString(value);
        } catch (IOException e) {
            throw new IllegalStateException("附件元数据序列化失败", e);
        }
    }
}

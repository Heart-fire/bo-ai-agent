package com.xinhuo.boaiagent.policy.ingestion;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xinhuo.boaiagent.policy.document.PolicyCorpusRepository;

import java.net.URI;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.UUID;

/** 本地任务入口，不读取远程数据源配置。 */
public final class PolicyIngestionCli {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            throw new IllegalArgumentException("用法：init 建表；fetch <计划JSON> <数据集目录>；import-html <数据集目录> <清单>；submit <操作键> <数据集目录> <清单>；work [任务上限] [并发数]；status <任务编号>");
        }
        ObjectMapper mapper = new ObjectMapper();
        String url = env("POLICY_INGEST_JDBC_URL", "jdbc:postgresql://127.0.0.1:55432/policy_agent_local");
        // 仅允许访问专用本机库。
        if (!url.startsWith("jdbc:postgresql://")) {
            throw new IllegalArgumentException("请使用本机数据库连接地址");
        }
        URI address = URI.create(url.substring("jdbc:".length()));
        if (!Set.of("127.0.0.1", "localhost", "[::1]").contains(address.getHost())
                || !"/policy_agent_local".equals(address.getPath()) || address.getQuery() != null || address.getUserInfo() != null) {
            throw new IllegalArgumentException("此入口仅允许连接本机 policy_agent_local 库");
        }
        String user = env("POLICY_INGEST_DB_USER", "policy_dev");
        String password = env("POLICY_INGEST_DB_PASSWORD", "policy_local_dev");
        var repository = new IngestTaskRepository(() -> {
            var properties = new java.util.Properties();
            properties.setProperty("user", user);
            properties.setProperty("password", password);
            properties.setProperty("connectTimeout", "5");
            properties.setProperty("socketTimeout", "15");
            return DriverManager.getConnection(url, properties);
        });
        var corpus = new PolicyCorpusRepository(() -> DriverManager.getConnection(url, user, password));
        Object output;
        switch (args[0]) {
            case "init" -> {
                requireArgs(args, 1);
                repository.initializeSchema();
                corpus.initializeSchema();
                new com.xinhuo.boaiagent.policy.preparation.PreparationRepository(
                        () -> DriverManager.getConnection(url, user, password)).initializeSchema();
                output = java.util.Map.of("schemas", java.util.List.of("policy_ingestion", "policy_corpus", "policy_preparation"), "version", 1);
            }
            case "fetch" -> {
                requireArgs(args, 3);
                var plan = mapper.readValue(Path.of(args[1]).toFile(), OfficialCorpusFetcher.Plan.class);
                Path manifest = OfficialCorpusFetcher.live().fetch(plan, Path.of(args[2]));
                output = java.util.Map.of("manifest", manifest.toString(), "validation",
                        new CorpusManifestValidator().validate(Path.of(args[2]), manifest));
            }
            case "import-html" -> {
                requireArgs(args, 3);
                output = new HtmlCorpusImporter(corpus).importManifest(Path.of(args[1]), Path.of(args[2]), null, null);
            }
            case "submit" -> {
                requireArgs(args, 4);
                var input = ManifestValidationInput.capture(Path.of(args[2]), Path.of(args[3]));
                output = view(repository.submit(args[1], mapper.writeValueAsString(input), 3));
            }
            case "work" -> {
                if (args.length > 3) {
                    throw new IllegalArgumentException("用法：work [任务上限，默认100] [并发数，默认1]");
                }
                int limit = args.length > 1 ? Integer.parseInt(args[1]) : 100;
                int concurrency = args.length > 2 ? Integer.parseInt(args[2]) : 1;
                output = new ManifestValidationWorker(repository).runAvailable(limit, concurrency);
            }
            case "status" -> {
                requireArgs(args, 2);
                output = view(repository.find(UUID.fromString(args[1]))
                        .orElseThrow(() -> new IllegalArgumentException("任务不存在")));
            }
            default -> throw new IllegalArgumentException("命令不存在");
        }
        System.out.println(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(output));
    }

    private static java.util.Map<String, Object> view(IngestTask task) throws Exception {
        var output = new LinkedHashMap<String, Object>();
        output.put("id", task.id());
        output.put("operationKey", task.operationKey());
        output.put("taskType", "VALIDATE_MANIFEST");
        output.put("status", task.status());
        output.put("attempts", task.attempts());
        output.put("maxAttempts", task.maxAttempts());
        output.put("leaseExpiresAt", task.leaseExpiresAt() == null ? null : task.leaseExpiresAt().toString());
        output.put("lastErrorCode", task.lastErrorCode());
        output.put("result", task.result() == null ? null : new ObjectMapper().readTree(task.result()));
        return output;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void requireArgs(String[] args, int count) {
        if (args.length != count) {
            throw new IllegalArgumentException("命令参数数量不正确：" + args[0]);
        }
    }
}

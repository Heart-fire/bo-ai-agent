package io.github.heartfire.policytong.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 终端操作工具
 */
@Component
public class TerminalOperationTool {

    private static final Set<String> ALLOWED_COMMANDS = Set.of(
            "dir",
            "echo",
            "ipconfig",
            "whoami"
    );

    /**
     * 执行安全终端命令并返回输出
     * @param command 待执行命令
     * @return 处理结果
     */
    @Tool(description = "执行允许的终端命令并返回结果")
    public String executeTerminalCommand(
            @ToolParam(description = "需要执行的命令") String command) {

        String baseCommand = command.split(" ")[0];

        if (!ALLOWED_COMMANDS.contains(baseCommand)) {
            return "不允许执行该命令：" + baseCommand;
        }

        StringBuilder output = new StringBuilder();

        try {
            ProcessBuilder builder = new ProcessBuilder("cmd.exe", "/c", command);
            Process process = builder.start();

            BufferedReader stdout = new BufferedReader(
                    new InputStreamReader(process.getInputStream()));
            BufferedReader stderr = new BufferedReader(
                    new InputStreamReader(process.getErrorStream()));

            String line;

            while ((line = stdout.readLine()) != null) {
                output.append(line).append("\n");
            }

            while ((line = stderr.readLine()) != null) {
                output.append("错误：").append(line).append("\n");
            }

            boolean finished = process.waitFor(10, TimeUnit.SECONDS);

            if (!finished) {
                process.destroy();
                return "命令执行超时。";
            }

            return output.toString();

        } catch (Exception e) {
            return "命令执行失败：" + e.getMessage();
        }
    }
}
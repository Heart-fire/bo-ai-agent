package io.github.heartfire.policytong.tools;

import cn.hutool.core.io.FileUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import io.github.heartfire.policytong.constant.FileConstant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.io.File;

/**
 * 资源下载工具
 */
@Slf4j
@Component
public class ResourceDownloadTool {

    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024; // 最大十兆字节

    @Tool(description = "下载文件或图片并保存到本地目录")
    public String downloadResource(
            @ToolParam(description = "资源完整地址") String url,
            @ToolParam(description = "保存的文件名") String fileName) {

        if (!url.startsWith("http")) {
            return "资源地址无效，仅支持网页协议。";
        }

        // 清理文件名
        fileName = fileName.replaceAll("[^a-zA-Z0-9._-]", "_");

        String fileDir = FileConstant.FILE_SAVE_DIR + "/download";
        String filePath = fileDir + "/" + fileName;

        try {

            FileUtil.mkdir(fileDir);

            log.info("正在下载资源：{}", url);

            HttpResponse response = HttpRequest.get(url)
                    .header("User-Agent", "Mozilla/5.0")
                    .timeout(30000)
                    .execute();

            if (response.getStatus() != 200) {
                return "下载失败，状态码：" + response.getStatus();
            }

            byte[] data = response.bodyBytes();

            if (data.length > MAX_FILE_SIZE) {
                return "文件过大，最多允许十兆字节。";
            }

            File file = new File(filePath);
            FileUtil.writeBytes(data, file);

            return """
                    下载完成。

                    文件路径：%s
                    文件大小：%d 字节
                    """.formatted(filePath, file.length());

        } catch (Exception e) {
            log.error("下载失败", e);
            return "下载失败：" + e.getMessage();
        }
    }
}
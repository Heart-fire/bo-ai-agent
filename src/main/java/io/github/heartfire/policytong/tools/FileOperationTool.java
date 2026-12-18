package io.github.heartfire.policytong.tools;

import cn.hutool.core.io.FileUtil;
import io.github.heartfire.policytong.constant.FileConstant;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 文件操作工具类（提供文件读写功能）
 */
@Component
public class FileOperationTool {

    private final String FILE_DIR = FileConstant.FILE_SAVE_DIR + "/file";

    @Tool(description = """
        读取工作目录中的文本文件，只传文件名。
        """)
    public String readFile(
            @ToolParam(description = "需要读取的文件名，例如 result.txt")
            String fileName) {

        String filePath = FILE_DIR + "/" + fileName;

        try {
            return FileUtil.readUtf8String(filePath);
        } catch (Exception e) {
            return "读取文件失败：" + e.getMessage();
        }
    }

    @Tool(description = """
        将正文保存到工作目录，用于记录中间结果或最终内容。
        """)
    public String writeFile(
            @ToolParam(description = "保存的文件名，例如 result.txt")
            String fileName,

            @ToolParam(description = "需要保存的正文")
            String content
    ) {

        String filePath = FILE_DIR + "/" + fileName;

        try {
            FileUtil.mkdir(FILE_DIR);
            FileUtil.writeUtf8String(content, filePath);
            return "文件已保存：" + filePath;
        } catch (Exception e) {
            return "保存文件失败：" + e.getMessage();
        }
    }
}
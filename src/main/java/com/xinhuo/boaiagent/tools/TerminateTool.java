package com.xinhuo.boaiagent.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

/**
 * 终止工具（作用是让自主规划智能体能够合理地中断）
 */
@Component
public class TerminateTool {

    @Tool(description = """
    已回答请求或无法继续查证时结束研究；不代表官方受理或资格认定。
    """)
    public String doTerminate() {
        return "任务结束";
    }
}
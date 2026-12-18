package io.github.heartfire.policytong.demo.invoke;

import jakarta.annotation.Resource;
import org.springframework.ai.chat.model.StreamingChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 模型调用示例，默认不在启动时执行。
 */
@Component
@ConditionalOnProperty(name = "policy.demo.invoke-on-startup", havingValue = "true")
public class SpringAiInvoke implements CommandLineRunner {

    @Resource
    private StreamingChatModel dashscopeStreamingChatModel;
    @Override
    public void run(String... args) {

        dashscopeStreamingChatModel
                .stream(new Prompt("你好"))
                .doOnNext(resp -> {
                    System.out.print(
                            resp.getResult().getOutput().getText()
                    );
                })
                .blockLast();
    }
}

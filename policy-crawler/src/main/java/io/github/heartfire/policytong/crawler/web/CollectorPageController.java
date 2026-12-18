package io.github.heartfire.policytong.crawler.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** 根路径跳转到抓取管理单页。 */
@Controller
public class CollectorPageController {
    @GetMapping({"/", "/collector", "/collector/"})
    public String index() {
        return "redirect:/collector/index.html";
    }
}

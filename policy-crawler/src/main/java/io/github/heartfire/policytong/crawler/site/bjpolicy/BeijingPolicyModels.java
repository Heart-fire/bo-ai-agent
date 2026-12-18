package io.github.heartfire.policytong.crawler.site.bjpolicy;

import java.time.LocalDate;
import java.util.List;

/** 北京政策站点列表/详情解析结果模型（对应 bjpolicy 旧解析逻辑，去除公司内部类型）。 */
public final class BeijingPolicyModels {
    private BeijingPolicyModels() { }

    public record ListItem(String title, String url, String externalId, String itemId, String itemMd5,
                           List<RelatedLink> related) { }

    public record RelatedLink(String id, String title, String url) { }

    public record ListPage(int currentPage, int totalPage, List<ListItem> items) { }

    public record AttachmentCandidate(String attachmentId, String anchorText, String url, String finalUrl,
                                      String relationHint) { }

    public record ParsedDetail(String title, String documentNo, List<String> issuingOrgans, String subject,
                               LocalDate writtenTime, LocalDate publishTime, LocalDate implementationDate,
                               LocalDate abolitionDate, String validityRaw, String validityStatus,
                               String source, String region, String documentSpecies, String bodyHtml,
                               String bodyText, String contentMd5, List<AttachmentCandidate> attachments) { }
}

package io.github.heartfire.policytong.crawler;

import io.github.heartfire.policytong.crawler.site.bjpolicy.BeijingPolicyParser;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class BeijingPolicyParserTest {
    private final BeijingPolicyParser parser = new BeijingPolicyParser();

    @Test
    void parsesListPageWithPaginationRelatedAndStableItemIdentity() throws Exception {
        String json = """
                {
                  "cpage": 1,
                  "totalPage": 12,
                  "docList": [
                    {"title":"北京市测试政策","url":"https://www.beijing.gov.cn/zhengce/zhengcefagui/202601/t20260105_4400940.html",
                     "xgjd":[{"id":"1","title":"解读","url":"https://www.beijing.gov.cn/zhengce/zcjd/202601/t20260106_4401000.html"}]},
                    {"title":"第二条政策","url":"https://www.beijing.gov.cn/zhengce/zhengcefagui/202601/t20260104_4400800.html"}
                  ]
                }
                """;
        var page = parser.parseListPage(json);
        assertEquals(1, page.currentPage());
        assertEquals(12, page.totalPage());
        assertEquals(2, page.items().size());
        var item = page.items().get(0);
        assertEquals("北京市测试政策", item.title());
        assertEquals("4400940", item.externalId());
        assertEquals("北京市测试政策_4400940", item.itemId());
        assertTrue(item.itemMd5().matches("[0-9a-f]{64}"));
        assertEquals(1, item.related().size());
        assertEquals("解读", item.related().get(0).title());
        assertEquals("4400800", page.items().get(1).externalId());
    }

    @Test
    void parsesDetailMetadataBodyAttachmentsAndCleansNoise() {
        String html = """
                <html><head><title>页面标题</title></head><body>
                <ul class="doc-info clearfix">
                  <li>[主题分类]<span>综合政务</span></li>
                  <li>[发文机构]<span>北京市人民政府;北京市人力资源和社会保障局</span></li>
                  <li>[联合发文单位]<span>北京市财政局、北京市人民政府</span></li>
                  <li>[成文日期]<span>2026年01月01日</span></li>
                  <li>[发文字号]<span><span class="fwzhdz">京政发</span><span class="fwzhnf">〔2026〕</span><span class="fwzhxh">1号</span></span></li>
                  <li>[发布日期]<span>2026-01-05</span></li>
                  <li>[实施日期]<span>2026/02/01</span></li>
                  <li>[废止日期]<span></span></li>
                  <li>[有效性]<span>是</span></li>
                  <li>[文件来源]<span>北京市人民政府</span></li>
                </ul>
                <div class="mainTextBox">
                  <div id="div_div">下载区域</div>
                  <script>bad()</script>
                  <h1>北京市测试政策</h1>
                  <p>正文第一段，补贴标准为每月 2000 元。</p>
                  <table><tr><th>项目</th><th>金额</th></tr><tr><td>租房</td><td>3000 元</td></tr></table>
                  <p><a href="/files/P020.doc">附件：补贴标准</a>
                     <a href="./files/missing.pdf">失败附件</a>
                     <a href="https://www.beijing.gov.cn/zhengce/other.html">外部链接</a></p>
                  <img src="./img/chart.png" title="一图读懂">
                </div>
                </body></html>
                """;
        String url = "https://www.beijing.gov.cn/zhengce/zhengcefagui/202601/t20260105_4400940.html";
        var detail = parser.parseDetail(html, url, "北京市测试政策");
        assertEquals("北京市测试政策", detail.title());
        assertEquals("京政发〔2026〕1号", detail.documentNo());
        assertEquals(java.util.List.of("北京市人民政府", "北京市人力资源和社会保障局", "北京市财政局"), detail.issuingOrgans());
        assertEquals("综合政务", detail.subject());
        assertEquals(LocalDate.of(2026, 1, 1), detail.writtenTime());
        assertEquals(LocalDate.of(2026, 1, 5), detail.publishTime());
        assertEquals(LocalDate.of(2026, 2, 1), detail.implementationDate());
        assertNull(detail.abolitionDate());
        assertEquals("是", detail.validityRaw());
        assertEquals("VALID", detail.validityStatus());
        assertEquals("北京市人民政府", detail.source());
        assertEquals("北京市", detail.region());
        assertTrue(detail.contentMd5().matches("[0-9a-f]{64}"));

        assertFalse(detail.bodyHtml().contains("div_div"));
        assertFalse(detail.bodyHtml().contains("bad()"));
        assertTrue(detail.bodyText().contains("2000 元"));
        assertEquals(3, detail.attachments().size());
        var image = detail.attachments().get(0);
        assertEquals("content_image", image.relationHint());
        assertEquals("一图读懂", image.anchorText());
        assertEquals("https://www.beijing.gov.cn/zhengce/zhengcefagui/202601/img/chart.png", image.url());
        var doc = detail.attachments().get(1);
        assertEquals("annex", doc.relationHint());
        assertEquals("附件：补贴标准", doc.anchorText());
        assertEquals("https://www.beijing.gov.cn/files/P020.doc", doc.url());
        assertEquals("https://www.beijing.gov.cn/zhengce/zhengcefagui/202601/files/missing.pdf",
                detail.attachments().get(2).url());
        assertTrue(detail.attachments().stream().noneMatch(a -> a.url().contains("other.html")));
    }

    @Test
    void toleratesMissingMetadataAndDetectsInvalidValidity() {
        String html = """
                <html><body><div class="mainTextBox"><p>只有正文没有元数据，但内容长度足以入库。</p></div></body></html>
                """;
        var detail = parser.parseDetail(html, "https://www.beijing.gov.cn/a.html", "标题");
        assertNull(detail.documentNo());
        assertTrue(detail.issuingOrgans().isEmpty());
        assertEquals("UNKNOWN", detail.validityStatus());
        assertTrue(detail.bodyText().contains("只有正文"));

        String placeholderSource = """
                <ul class="doc-info clearfix"><li>[文件来源]<span>政府公报 年 第期(总第期)</span></li></ul>
                <div class="mainTextBox"><p>来源占位符不应作为真实来源，正文长度足够。</p></div>
                """;
        assertNull(parser.parseDetail(placeholderSource, "https://www.beijing.gov.cn/c.html", "标题").source());

        String invalid = """
                <ul class="doc-info clearfix"><li>[有效性]<span>否</span></li></ul>
                <div class="mainTextBox"><p>已废止政策正文，内容长度足够用于测试。</p></div>
                """;
        assertEquals("INVALID", parser.parseDetail(invalid, "https://www.beijing.gov.cn/b.html", "标题").validityStatus());
    }

    @Test
    void derivesDistrictRegionAndEffectiveDateFromIssueClause() {
        String tongzhou = """
                <ul class="doc-info clearfix">
                  <li>[发文机构]<span>北京市通州区人力资源和社会保障局</span></li>
                  <li>[成文日期]<span>2026年11月12日</span></li>
                  <li>[发布日期]<span>2026-12-02</span></li>
                </ul>
                <div class="mainTextBox"><h1>通州区办法</h1><p>第三十二条 本办法自印发之日起施行。</p></div>
                """;
        var detail = parser.parseDetail(tongzhou,
                "https://www.beijing.gov.cn/zhengce/zhengcefagui/202612/t20261202_4962451.html",
                "北京市通州区人力资源和社会保障局关于印发《通州区办法》的通知");
        assertEquals("通州区", detail.region());
        assertEquals(LocalDate.of(2026, 11, 12), detail.implementationDate());

        String daxing = """
                <ul class="doc-info clearfix">
                  <li>[发文机构]<span>北京市大兴区新兴产业促进服务中心</span></li>
                  <li>[成文日期]<span>2026年12月7日</span></li>
                  <li>[发布日期]<span>2026-12-07</span></li>
                </ul>
                <div class="mainTextBox"><p>现决定废止《大兴区核心团队奖励和服务办法》。本通知自发布之日起施行。</p></div>
                """;
        var abolish = parser.parseDetail(daxing, "https://www.beijing.gov.cn/a.html", "关于废止《大兴区核心团队奖励和服务办法》的通知");
        assertEquals("大兴区", abolish.region());
        assertEquals(LocalDate.of(2026, 12, 7), abolish.implementationDate());

        String organOnly = """
                <ul class="doc-info clearfix"><li>[发文机构]<span>北京市顺义区城市管理委员会</span></li></ul>
                <div class="mainTextBox"><p>规划内容说明正文，内容长度足够用于解析测试。</p></div>
                """;
        var shunyi = parser.parseDetail(organOnly, "https://www.beijing.gov.cn/b.html", "部分街区户外广告设施设置规划");
        assertEquals("顺义区", shunyi.region());
        assertNull(shunyi.implementationDate(), "没有施行日期条款时不得把发布日期当实施日期");
    }
}

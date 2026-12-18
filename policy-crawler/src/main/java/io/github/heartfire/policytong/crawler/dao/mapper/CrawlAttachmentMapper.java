package io.github.heartfire.policytong.crawler.dao.mapper;

import io.github.heartfire.policytong.crawler.domain.CrawlModels;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface CrawlAttachmentMapper {
    Long insert(CrawlModels.Attachment attachment);

    int markSuccess(@Param("id") Long id, @Param("rawKey") String rawKey, @Param("rawSha256") String rawSha256,
                    @Param("sizeBytes") long sizeBytes, @Param("contentType") String contentType,
                    @Param("downloadedAt") OffsetDateTime downloadedAt);

    int markFailed(@Param("id") Long id, @Param("retryCount") int retryCount,
                   @Param("errorMessage") String errorMessage);

    long countDownloadedFilesBySite(@Param("siteCode") String siteCode);

    CrawlModels.AttachmentStats statsByRun(@Param("runId") Long runId);

    List<CrawlModels.Attachment> listByGuide(@Param("guideId") Long guideId);
}

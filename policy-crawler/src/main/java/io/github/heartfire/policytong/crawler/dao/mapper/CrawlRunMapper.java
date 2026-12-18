package io.github.heartfire.policytong.crawler.dao.mapper;

import io.github.heartfire.policytong.crawler.domain.CrawlModels;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

@Mapper
public interface CrawlRunMapper {
    Long insert(CrawlModels.Run run);

    Optional<CrawlModels.Run> findById(@Param("id") Long id);

    Optional<CrawlModels.Run> findBySiteAndBatch(@Param("siteCode") String siteCode, @Param("batchId") String batchId);

    CrawlModels.SiteRunStats statsBySite(@Param("siteCode") String siteCode);

    int countActiveBySite(@Param("siteCode") String siteCode);

    Optional<CrawlModels.Run> findPreviousValidRun(@Param("siteCode") String siteCode, @Param("beforeId") Long beforeId);

    int updateStage(@Param("id") Long id, @Param("stage") String stage, @Param("status") String status,
                    @Param("errorCode") String errorCode, @Param("errorMessage") String errorMessage);

    int updateCounts(@Param("id") Long id, @Param("rootCount") int rootCount, @Param("indexCount") int indexCount,
                     @Param("guideCount") int guideCount, @Param("successCount") int successCount,
                     @Param("failedCount") int failedCount, @Param("skippedCount") int skippedCount,
                     @Param("attachmentCount") int attachmentCount);

    int finish(@Param("id") Long id, @Param("status") String status, @Param("reportJson") String reportJson,
               @Param("errorCode") String errorCode, @Param("errorMessage") String errorMessage);

    int requestStop(@Param("id") Long id);

    int resetForResume(@Param("id") Long id);

    int updateVectorStatus(@Param("id") Long id, @Param("vectorStatus") String vectorStatus,
                           @Param("vectorError") String vectorError,
                           @Param("vectorResult") String vectorResult,
                           @Param("vectorTriggeredAt") java.time.OffsetDateTime vectorTriggeredAt);

    int markInterruptedRuns();

    int markInterruptedVectorTriggers();

    List<CrawlModels.Run> list(@Param("siteCode") String siteCode, @Param("status") String status,
                               @Param("limit") int limit, @Param("offset") int offset);
}

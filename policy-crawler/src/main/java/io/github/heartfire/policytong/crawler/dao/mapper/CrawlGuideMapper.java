package io.github.heartfire.policytong.crawler.dao.mapper;

import io.github.heartfire.policytong.crawler.domain.CrawlModels;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

@Mapper
public interface CrawlGuideMapper {
    Long insert(CrawlModels.Guide guide);

    Optional<CrawlModels.Guide> findById(@Param("id") Long id);

    Optional<CrawlModels.Guide> findByRunAndItemMd5(@Param("runId") Long runId, @Param("itemMd5") String itemMd5);

    List<CrawlModels.Guide> listByRun(@Param("runId") Long runId);

    int updateChange(@Param("id") Long id, @Param("changeType") String changeType,
                     @Param("changeDetailJson") String changeDetailJson);

    int countByRun(@Param("runId") Long runId);

    List<CrawlModels.ChangeCount> countByChangeType(@Param("runId") Long runId);

    List<CrawlModels.Guide> listPage(@Param("siteCode") String siteCode, @Param("runId") Long runId,
                                     @Param("changeType") String changeType, @Param("keyword") String keyword,
                                     @Param("limit") int limit, @Param("offset") int offset);

    int countPage(@Param("siteCode") String siteCode, @Param("runId") Long runId,
                  @Param("changeType") String changeType, @Param("keyword") String keyword);
}

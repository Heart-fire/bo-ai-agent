package io.github.heartfire.policytong.crawler.dao.mapper;

import io.github.heartfire.policytong.crawler.domain.CrawlModels;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

@Mapper
public interface CrawlIndexMapper {
    Long insert(CrawlModels.Index index);

    Optional<CrawlModels.Index> findById(@Param("id") Long id);

    Optional<CrawlModels.Index> findByRunAndItemMd5(@Param("runId") Long runId, @Param("itemMd5") String itemMd5);

    List<CrawlModels.Index> listByRun(@Param("runId") Long runId);

    List<CrawlModels.Index> listPendingByRun(@Param("runId") Long runId, @Param("limit") int limit);

    List<CrawlModels.StatusCount> countByStatus(@Param("runId") Long runId);

    int updateStatus(@Param("id") Long id, @Param("status") String status, @Param("errorCode") String errorCode);

    int markIgnoredDuplicates(@Param("runId") Long runId);
}

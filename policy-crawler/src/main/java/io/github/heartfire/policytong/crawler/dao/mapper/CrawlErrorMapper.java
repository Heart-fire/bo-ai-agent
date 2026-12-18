package io.github.heartfire.policytong.crawler.dao.mapper;

import io.github.heartfire.policytong.crawler.domain.CrawlModels;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface CrawlErrorMapper {
    Long insert(CrawlModels.Error error);

    List<CrawlModels.Error> listByRun(@Param("runId") Long runId, @Param("stage") String stage,
                                      @Param("limit") int limit, @Param("offset") int offset);
}

package io.github.heartfire.policytong.crawler.dao.mapper;

import io.github.heartfire.policytong.crawler.domain.CrawlModels;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;

@Mapper
public interface CrawlScheduleMapper {
    CrawlModels.ScheduleConfig get();

    int upsert(CrawlModels.ScheduleConfig config);

    int markScheduled(@Param("date") LocalDate date, @Param("runId") Long runId);
}

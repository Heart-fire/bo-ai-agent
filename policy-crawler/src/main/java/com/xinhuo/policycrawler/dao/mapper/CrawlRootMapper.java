package com.xinhuo.policycrawler.dao.mapper;

import com.xinhuo.policycrawler.domain.CrawlModels;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface CrawlRootMapper {
    Long insert(CrawlModels.Root root);

    List<CrawlModels.Root> listByRun(@Param("runId") Long runId);
}

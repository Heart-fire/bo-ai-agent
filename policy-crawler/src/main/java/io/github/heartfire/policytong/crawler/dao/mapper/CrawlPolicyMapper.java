package io.github.heartfire.policytong.crawler.dao.mapper;

import io.github.heartfire.policytong.crawler.domain.CrawlModels;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Mapper
public interface CrawlPolicyMapper {
    Optional<CrawlModels.Policy> findBySiteAndExternalForUpdate(@Param("siteCode") String siteCode,
                                                                @Param("externalId") String externalId);

    Long insert(CrawlModels.Policy policy);

    int update(@Param("id") Long id, @Param("title") String title, @Param("documentNo") String documentNo,
               @Param("publishTime") LocalDate publishTime, @Param("validityStatus") String validityStatus,
               @Param("contentMd5") String contentMd5, @Param("fingerprint") String fingerprint,
               @Param("snapshotJson") String snapshotJson, @Param("changeType") String changeType,
               @Param("runId") Long runId, @Param("guideId") Long guideId);

    int countBySite(@Param("siteCode") String siteCode);

    List<CrawlModels.Policy> listBySite(@Param("siteCode") String siteCode, @Param("limit") int limit,
                                        @Param("offset") int offset);
}

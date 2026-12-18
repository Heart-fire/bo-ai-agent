package io.github.heartfire.policytong.policy.document;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class PolicyMetadataHashTest {

    private static PolicyCorpusRepository.VersionMetadata metadata(String organsJson, String abolition) {
        return new PolicyCorpusRepository.VersionMetadata("京测〔2026〕1号", organsJson, "北京市", "通知",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 10),
                abolition == null ? null : LocalDate.parse(abolition), "VALID", "现行有效");
    }

    @Test void sameMetadataInDifferentJsonWhitespaceProducesSameSnapshotHash() {
        assertEquals(metadata("[\"合成市人力资源和社会保障局\",\"合成市财政局\"]", "2027-12-31").metadataSha256(),
                metadata("[ \"合成市人力资源和社会保障局\" , \"合成市财政局\" ]", "2027-12-31").metadataSha256());
    }

    @Test void changingOnlyAbolitionDateOrValidityProducesDifferentSnapshotHash() {
        assertNotEquals(metadata("[\"合成市人力资源和社会保障局\"]", "2027-12-31").metadataSha256(),
                metadata("[\"合成市人力资源和社会保障局\"]", "2026-12-31").metadataSha256());
        var effective = new PolicyCorpusRepository.VersionMetadata("", "[]", "", "", null, null, null, null,
                "UNKNOWN", "");
        var invalid = new PolicyCorpusRepository.VersionMetadata("", "[]", "", "", null, null, null, null,
                "INVALID", "已废止");
        assertNotEquals(effective.metadataSha256(), invalid.metadataSha256());
    }

    @Test void missingDatesHashAsEmptyRatherThanNullText() {
        assertEquals(metadata("[\"合成市人力资源和社会保障局\"]", null).metadataSha256(),
                metadata("[\"合成市人力资源和社会保障局\"]", null).metadataSha256());
        assertNotEquals(metadata("[\"合成市人力资源和社会保障局\"]", null).metadataSha256(),
                metadata("[\"合成市财政局\",\"合成市人力资源和社会保障局\"]", null).metadataSha256());
    }
}

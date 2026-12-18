package io.github.heartfire.policytong.policy.ingestion;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PolicyUpdatePlanTest {

    @Test void parsesNewAndChangedTargetsAndIgnoresUnchanged() throws Exception {
        String json = """
                {
                  "schema_version":"1.0",
                  "source_id":"beijing-gov-policy",
                  "batch_id":"bj-change-002",
                  "manifest_key":"capture/beijing-gov-policy/bj-change-002/manifest.jsonl",
                  "new_count":1,
                  "changed_count":1,
                  "unchanged_count":2,
                  "items":[
                    {"external_id":"4400940","change_type":"CHANGED","title":"政策一","url":"https://a/1",
                     "document_no":"京政发〔2026〕1号","content_md5":"abc","changed_fields":["contentMd5","title"]},
                    {"external_id":"4400800","change_type":"NEW","title":"政策二","url":"https://a/2",
                     "changed_fields":[]},
                    {"external_id":"4400900","change_type":"UNCHANGED","title":"政策三","url":"https://a/3"}
                  ]
                }
                """;
        var plan = PolicyUpdatePlan.parse(json.getBytes(StandardCharsets.UTF_8));
        assertEquals("beijing-gov-policy", plan.sourceId());
        assertEquals("bj-change-002", plan.batchId());
        assertEquals("capture/beijing-gov-policy/bj-change-002/manifest.jsonl", plan.manifestKey());
        assertEquals(1, plan.newCount());
        assertEquals(1, plan.changedCount());
        assertEquals(2, plan.unchangedCount());
        assertEquals(Set.of("4400940", "4400800"), plan.targetExternalIds());
        assertEquals(java.util.List.of("contentMd5", "title"), plan.items().getFirst().changedFields());
    }

    @Test void derivesCountsWhenCountersAreMissing() throws Exception {
        String json = """
                {"schema_version":"1.0","source_id":"s","batch_id":"b","manifest_key":"m",
                 "items":[{"external_id":"1","change_type":"CHANGED"},{"external_id":"2","change_type":"UNCHANGED"}]}
                """;
        var plan = PolicyUpdatePlan.parse(json.getBytes(StandardCharsets.UTF_8));
        assertEquals(0, plan.newCount());
        assertEquals(1, plan.changedCount());
        assertEquals(1, plan.unchangedCount());
        assertEquals(Set.of("1"), plan.targetExternalIds());
    }

    @Test void rejectsWrongSchemaOrIllegalChangeType() {
        byte[] wrongSchema = "{\"schema_version\":\"2.0\"}".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> PolicyUpdatePlan.parse(wrongSchema));
        byte[] badType = """
                {"schema_version":"1.0","source_id":"s","batch_id":"b","manifest_key":"m",
                 "items":[{"external_id":"1","change_type":"REMOVED"}]}
                """.getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> PolicyUpdatePlan.parse(badType));
        byte[] missingManifest = """
                {"schema_version":"1.0","source_id":"s","batch_id":"b","items":[]}
                """.getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> PolicyUpdatePlan.parse(missingManifest));
        byte[] empty = new byte[0];
        assertThrows(IllegalArgumentException.class, () -> PolicyUpdatePlan.parse(empty));
    }

    @Test void allUnchangedBatchHasNoTargets() throws Exception {
        String json = """
                {"schema_version":"1.0","source_id":"s","batch_id":"b","manifest_key":"m",
                 "new_count":0,"changed_count":0,"unchanged_count":1,
                 "items":[{"external_id":"1","change_type":"UNCHANGED"}]}
                """;
        var plan = PolicyUpdatePlan.parse(json.getBytes(StandardCharsets.UTF_8));
        assertTrue(plan.targetExternalIds().isEmpty());
    }
}

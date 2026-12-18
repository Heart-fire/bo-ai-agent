package io.github.heartfire.policytong.policy.config;

import io.github.heartfire.policytong.config.WritingTypeCatalog;
import io.github.heartfire.policytong.config.WritingTypeProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WritingTypeCatalogTest {
    private static WritingTypeProperties.Type type(String id, String label) {
        var t = new WritingTypeProperties.Type(); t.setId(id); t.setLabel(label); t.setDescription(label + "说明"); return t;
    }

    @Test void listsTypesAndResolvesWhitelistIdsOnly() {
        var props = new WritingTypeProperties();
        props.setTypes(List.of(type("general", "通用公文"), type("notice", "通知")));
        var catalog = new WritingTypeCatalog(props);
        assertEquals(List.of("general", "notice"), catalog.list().stream().map(WritingTypeCatalog.TypeView::id).toList());
        assertEquals("通知", catalog.find("NOTICE").orElseThrow().label());
        assertTrue(catalog.find("unknown").isEmpty());
        assertTrue(catalog.find("").isEmpty());
    }

    @Test void rejectsInvalidOrDuplicateTypeIds() {
        var props = new WritingTypeProperties();
        props.setTypes(List.of(type("Bad Id", "坏类型")));
        assertThrows(IllegalStateException.class, () -> new WritingTypeCatalog(props));
        var duplicate = new WritingTypeProperties();
        duplicate.setTypes(List.of(type("notice", "通知"), type("notice", "重复")));
        assertThrows(IllegalStateException.class, () -> new WritingTypeCatalog(duplicate));
    }
}

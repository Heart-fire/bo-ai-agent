package io.github.heartfire.policytong.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** 写作类型目录；前端只允许提交白名单中的类型 ID。 */
public final class WritingTypeCatalog {
    public record TypeView(String id, String label, String description) { }

    private final Map<String, TypeView> types = new LinkedHashMap<>();

    public WritingTypeCatalog(WritingTypeProperties properties) {
        if (properties == null || properties.getTypes() == null) return;
        for (WritingTypeProperties.Type type : properties.getTypes()) {
            if (type == null || type.getId() == null || type.getId().isBlank()
                    || !type.getId().trim().matches("[a-z0-9-]{1,32}"))
                throw new IllegalStateException("写作类型 ID 格式无效");
            String id = type.getId().trim().toLowerCase(Locale.ROOT);
            if (types.containsKey(id)) throw new IllegalStateException("写作类型 ID 重复：" + id);
            String label = type.getLabel() == null || type.getLabel().isBlank() ? id : type.getLabel().trim();
            String description = type.getDescription() == null ? "" : type.getDescription().trim();
            types.put(id, new TypeView(id, label, description));
        }
    }

    public List<TypeView> list() { return List.copyOf(types.values()); }

    public Optional<TypeView> find(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        return Optional.ofNullable(types.get(id.trim().toLowerCase(Locale.ROOT)));
    }
}

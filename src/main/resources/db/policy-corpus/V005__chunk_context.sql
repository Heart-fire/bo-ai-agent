-- WeKnora 风格分块升级：片段携带标题面包屑上下文（不占正文，用于 embedding 文本；原文 text 保持不变）
ALTER TABLE policy_corpus.t_policy_chunk
    ADD COLUMN IF NOT EXISTS context_header TEXT NOT NULL DEFAULT '';

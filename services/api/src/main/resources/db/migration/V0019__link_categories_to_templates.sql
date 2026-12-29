-- F-005 分类到预置行的链接（需求 25、补充说明第 21 条；决策 18；设计 1.4.2、3.1 节）：categories 加 template_id（外键到 category_templates）。
-- 系统代建的行（手续费、汇兑损益）按这个链接找分类——分类在 F-003 里可以改名、隐藏、合并、删除，按名字找会落空。
-- 回填的规则：从预置行复制来的、一级的、还没改名的分类按 (type, name) 认回去；改过名的认不出来，
-- 由运行时“先按链接、再按名字、再补建”兜住（PresetCategoryLocator）。
ALTER TABLE categories ADD COLUMN template_id uuid;

-- 回填：从预置行复制来的、一级的、还没改名的分类按 (type, name) 认回去
UPDATE categories c
    SET template_id = t.id
    FROM category_templates t
    WHERE t.type = c.type AND t.name = c.name AND c.parent_id IS NULL AND c.is_preset;

ALTER TABLE categories
    ADD CONSTRAINT fk_categories_template FOREIGN KEY (template_id) REFERENCES category_templates (id);
-- 外键的列要有索引（数据库规范 6.1）：系统代建的行按链接找分类
CREATE INDEX ix_categories_template_id ON categories (template_id);

--
-- 栏目增加「固定」标记：固定栏目由系统内置，管理员不可删除、不可改名。
-- 既有库里的内置栏目（校园新闻/通知公告/活动风采）一并标记为固定。
--

ALTER TABLE public.news_column
    ADD COLUMN IF NOT EXISTS builtin boolean NOT NULL DEFAULT false;

UPDATE public.news_column
SET builtin = true
WHERE name IN ('校园新闻', '通知公告', '活动风采');

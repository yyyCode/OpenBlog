# 文章搜索现状与 ES 启用说明

> 日期：2026-11-23
> 目的：说明 OpenBlog 文章搜索的实现范围、默认运行状态，以及开启 Elasticsearch 的完整步骤。
> 结论：**搜索功能已完整实现（前后端 + 索引同步 + 管理端重建），但仓库默认 `openblog.search.enabled=false`，ES 未参与检索，运行时走 MySQL 降级搜索。**

---

## 1. 结论速览

| 问题 | 答案 |
|---|---|
| 代码里有没有搜索功能 | 有。公开搜索接口、前端搜索页、文章增删改的索引同步、ADMIN 全量重建索引均已实现 |
| 现在是不是用 ES 在搜 | 否。`application.yaml` 默认关闭 ES，`spring.elasticsearch.*` 整段注释，部署编排也没有 ES 依赖 |
| 关闭/故障时能不能搜 | 能。自动降级为 MySQL：标题/摘要 `LIKE` + 正文 `FULLTEXT`，对前端透明 |
| 开启要做什么 | 部署 ES + IK 分词插件 → 配置连接与开关 → 重启 → 调一次 reindex → 验证 |

---

## 2. 调用链

### 2.1 读路径（搜索）

```
BlogHeader 搜索框
  → /search 页面（SearchResultsView.vue）→ api/search.js
  → GET /api/v1/articles/search?keyword=&page=&size=&categoryId=&type=
  → ArticleSearchService.search()
      ├─ SearchOps 可用（ES 已启用）
      │    → ES 查询：title^3 / summary^2 / contentMarkdown^1
      │      + termFilter(status=PUBLISHED)
      │      + 排序：相关性 _score → publishedAt desc
      │    → 命中 ID 批量回查 articles（1 次 selectBatchIds），过滤非 PUBLISHED
      │    → 若 isDegraded / 抛异常 → 降级 MySQL
      └─ SearchOps 不存在（ES 未启用）
           → 直接 MySQL 降级
  → PageResult<ArticleListItemResponse>
```

### 2.2 写路径（索引同步）

```
发布 / 编辑 / 下线 / 删除文章（ArticleService）
  → ArticleIndexer.sync(article) / syncById(id) / remove(id)
      ├─ status == PUBLISHED → 组装 ArticleDocument（正文、作者、分类名批量查询）→ 写索引
      └─ 其它状态           → 删除索引文档
  → 组装或写入失败只打 WARN，不影响文章主流程
```

- 定时发布等只有 ID 的场景：`syncById()` 重新加载后同步。
- 管理端全量重建：`POST /api/v1/admin/search/reindex`（仅 ADMIN，带审计日志）——删除旧索引 → 按主键游标分页（每批 200）重新写入全部 `PUBLISHED` 文章。

---

## 3. 已实现能力

| 能力 | 说明 |
|---|---|
| 搜索框架 | `framework-elasticsearch`：`SearchOps`（index / bulkIndex / delete / search）、`SearchIndexManager`、`SearchIndexBootstrap`，全部内置异常兜底 |
| 索引文档 | `ArticleDocument`：标题/摘要/正文 IK 分词（索引 `ik_max_word`、检索 `ik_smart`）；分类、作者、状态、类型为 keyword；发布时间为 date |
| 索引名 | `openblog_articles`（由 `openblog.search.index-prefix` + `articles` 拼成，多环境可用前缀隔离） |
| 自动建索引 | 应用就绪后按 `auto-create-index` 幂等创建索引与 mapping，失败只 WARN，不影响启动 |
| 搜索接口 | `GET /api/v1/articles/search`，支持关键词、分页、分类、文章类型过滤 |
| 降级检索 | ES 未启用 / 不可用 / 异常时，MySQL：标题/摘要 `LIKE` + 正文 `MATCH ... AGAINST`（依赖 `ft_article_bodies_markdown` 全文索引） |
| 管理端重建 | 全量 reindex，返回总数 / 写入数 / 批次数 / 失败批次数 |
| 前端 | `BlogHeader` 搜索框、`/search` 结果页、分页展示 |

### 关键代码位置

| 关注点 | 文件 |
|---|---|
| 搜索服务与降级 | `OpenBlog-business/src/main/java/com/yqz/openblog/search/service/ArticleSearchService.java` |
| 索引同步 | `OpenBlog-business/src/main/java/com/yqz/openblog/search/service/ArticleIndexer.java` |
| 全量重建 | `OpenBlog-business/src/main/java/com/yqz/openblog/search/service/ArticleSearchReindexService.java` |
| 公开接口 | `.../search/controller/ArticleSearchController.java` |
| 管理端接口 | `.../search/controller/ArticleSearchAdminController.java` |
| 索引文档 | `.../search/document/ArticleDocument.java` |
| 索引定义 | `.../search/config/ArticleSearchIndexConfig.java` |
| 框架自动装配 | `OpenBlog-framework/framework-elasticsearch/.../SearchAutoConfiguration.java` |
| MySQL 降级 SQL | `OpenBlog-business/.../article/repo/ArticleMapper.java` |
| 前端 | `vue/src/api/search.js`、`vue/src/views/SearchResultsView.vue`、`vue/src/components/BlogHeader.vue` |

---

## 4. 当前运行状态

`OpenBlog-business/src/main/resources/application.yaml`：

```yaml
openblog:
  search:
    # 是否启用 ES 全文搜索。默认 false：不连接 ES，搜索直接走 MySQL。
    enabled: false
    index-prefix: "openblog_"
    auto-create-index: true
  # ES 连接信息走 Spring Boot 官方配置，例如：
  # elasticsearch:
  #   uris: http://localhost:9200
  #   username: elastic
  #   password: changeme
```

- `SearchAutoConfiguration` 仅在 `openblog.search.enabled=true` 时注册 `SearchOps`、`SearchIndexManager`、`SearchIndexBootstrap`；关闭时这些 Bean 不存在，`ArticleSearchService` 直接走 MySQL。
- `deploy/business/docker-compose.yml` 未注入任何 ES 配置，部署体系中也没有 ES 容器。
- 因此**以仓库默认配置启动时，搜索是 MySQL 全文检索**。若服务器挂载了外部 `application.yaml` 或注入了环境变量覆盖，请以启动日志为准（见 6.5 验证）。

---

## 5. 启用 ES 的步骤

### 5.1 部署 Elasticsearch 与 IK 分词插件

1. 部署与 Spring Boot 3.5 兼容的 Elasticsearch **8.x**。
2. 安装 IK 分词插件，版本必须与 ES 主版本严格一致：
   ```bash
   bin/elasticsearch-plugin install https://github.com/infinilabs/analysis-ik/releases/download/<ES_VERSION>/elasticsearch-analysis-ik-<ES_VERSION>.zip
   ```
3. 重启 ES，确认插件加载：
   ```bash
   curl -s http://<es-host>:9200/_cat/plugins?v
   ```

> mapping 使用 `ik_max_word` / `ik_smart`，缺插件会导致建索引失败，搜索会一直走降级。

### 5.2 配置连接与开关

任选一种方式（推荐外部 `application.yaml` 挂载，避免把密码打进镜像）：

```yaml
spring:
  elasticsearch:
    uris: http://10.21.76.221:9200
    username: elastic
    password: ${ES_PASSWORD}

openblog:
  search:
    enabled: true
    index-prefix: "openblog_"
    auto-create-index: true
```

或用环境变量（当前 compose 未内置，需要在 `deploy/business/docker-compose.yml` 的 `environment` 中补充）：

```yaml
environment:
  SPRING_ELASTICSEARCH_URIS: http://10.21.76.221:9200
  SPRING_ELASTICSEARCH_USERNAME: elastic
  SPRING_ELASTICSEARCH_PASSWORD: ${ES_PASSWORD}
  OPENBLOG_SEARCH_ENABLED: "true"
```

### 5.3 重启 business

容器化部署下重新部署或 `docker compose up -d` 使新配置生效。

### 5.4 全量重建索引

开启前已有存量文章必须重建，否则 ES 只能搜到重启后新发布/编辑的文章：

```bash
# 需要 ADMIN 的 JWT
curl -X POST 'https://<站点域名>/api/v1/admin/search/reindex' \
  -H 'Authorization: Bearer <ADMIN_TOKEN>'
```

返回示例字段：`total`（已发布文章总数）、`indexed`（实际写入数）、`batches`、`failedBatches`。`failedBatches > 0` 说明部分批次失败，需查日志后重试。

### 5.5 验证

1. 启动日志出现 `ES 索引初始化完成：1 个索引可用`；
2. ES 中索引与文档数正常：
   ```bash
   curl -s 'http://<es-host>:9200/openblog_articles/_count?pretty'
   ```
3. 调 `GET /api/v1/articles/search?keyword=xxx`，结果与排序正常；
4. 日志中不再出现 `ES 搜索不可用，降级到 MySQL`；
5. 抽测：发布一篇文章后能立即搜到，下线后搜不到。

### 5.6 回滚

把 `openblog.search.enabled` 改回 `false` 并重启即可，搜索立即回到 MySQL 降级路径，无数据迁移、无停机要求。

---

## 6. 注意事项

- **降级是有损的**：MySQL 路径只有标题/摘要模糊匹配 + 正文全文检索，没有 ES 的相关性权重（标题 3 / 摘要 2 / 正文 1）和同分排序，结果质量与排序会不同；接口契约不变。
- **数据库是唯一事实来源**：索引只存 `PUBLISHED` 文章；查询命中后仍会回表并再次过滤状态，索引短暂不一致不会把非发布文章暴露出去。
- **重建期间搜索为空**：reindex 会先删除旧索引，属于低频管理操作，不要在流量高峰执行。
- **FULLTEXT 索引前提**：MySQL 降级依赖 `sql/migrations/migrate-article-body.sql` 中的 `ft_article_bodies_markdown`，老库需确认该迁移已执行，否则正文检索会报错。
- **多环境隔离**：共用同一 ES 集群时，为每个环境配置不同的 `openblog.search.index-prefix`。
- **资源占用**：索引包含 Markdown 正文全文，需关注 ES 堆内存与磁盘；当前文章量级较小，单节点足够。
- **接口防护**：公开搜索接口已限制关键词 100 字符、单页最多 50 条，并对 `LIKE` 通配符做了转义；全量重建接口仅 ADMIN 可调用并记录审计日志。

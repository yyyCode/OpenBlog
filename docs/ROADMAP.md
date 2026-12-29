# OpenBlog 项目规划

> 最近更新：2026-12-30
> 只记录任务状态与待办；历史实现计划（plans）已完成使命并删除，需要时从 git 历史找回。

## 任务状态

| # | 任务 | 状态 | 结果 |
|---|------|------|------|
| 1 | 邮箱验证注册 | ✅ 已完成 | 注册验证码链路闭环：business 发码/校验 → 通知抽象层 → message Dubbo 直发（幂等：retries=0 + 幂等键 + 唯一索引） |
| 2 | 首页前端动态化 | ✅ 已完成 | 首页接入文章流、项目推荐、小公司榜单、论坛入口等真实接口；粒子首屏、滚动渐入、两屏全屏滚动等动效落地 |
| 3 | 部署 Docker 化 + 启动加速 | 🟡 容器化已完成，启动加速未做 | business / message / gateway / 前端均 Docker 化，CI 在自托管 Runner 上按变更链路独立构建部署 |

## 后续待办（非当前优先级）

- **启动加速**（任务 3 余项）：`spring.main.lazy-initialization`、GC 调优、AppCDS 或镜像分层缓存；启动耗时成为问题再单独立项
- 单元测试补充（覆盖仍在补）
- 版本号收敛到根 pom `dependencyManagement`（business / gateway / message 仍有显式版本号）
- `MybatisPlusMetaObjectHandler` 迁移至 framework 模块（当前仍在 `OpenBlog-business/.../config/`）

## 相关设计

- 通知服务化：`docs/designs/notification-mq-async.md`、`docs/superpowers/specs/2026-08-29-notification-service-split-design.md`
- 网关与安全：`docs/superpowers/specs/2026-08-29-gateway-module-design.md`、`docs/designs/api-gateway-security-ha.md`
- 首页与前端改版：`docs/superpowers/specs/2026-08-28-homepage-fullscreen-sections-design.md` 等

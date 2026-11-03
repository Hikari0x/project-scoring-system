# 项目评分系统

## 项目简介

- **name**: 项目评分系统
- **description**: 项目评分管理平台（三端：Web 管理/评分 + Spring Boot 后端 + 鸿蒙移动端学生评委端；管理员发布/导入项目，学生注册打分，双向评分）
- **version**: 1.0.0

## 技术栈

- **前端框架**: Vue 3 (Composition API, `<script setup>`)
- **构建**: Vite 5.x
- **语言**: JavaScript
- **路由**: Vue Router v4
- **状态管理**: Pinia
- **后端**: Spring Boot 3.5 + Java 21 + JPA + H2 + JWT
- **移动端(规划)**: ArkTS + ArkUI（Stage 模型），DevEco Studio 5.x，HarmonyOS NEXT（学生评委端，最后开发）
- **前端-后端**: `/api` 直连（开发时 Vite 代理到 :8180），不再使用 Mock

## 项目角色

### 评委
- 浏览项目
- 为项目打分

### 管理员
- 发布项目
- 获取评分



## 红线规则（测试失败标准）

以下情况视为功能缺陷，必须修复：

- ❌ **角色权限混乱**：评委看到管理员的发布项目功能
- ❌ **页面无响应式**：1024px以下布局崩溃
- ❌ **表单无验证**：空提交、格式错误
- ❌ **无空状态**：列表空时白屏
- ❌ **无加载状态**：接口调用无loading
- ❌ **路由跳转报错**
- ❌ **Console有error级别日志**

## 代码规范

### 命名规范
- **文件命名**: `kebab-case`（如 `student-dashboard.vue`）
- **组件命名**: `PascalCase`（如 `StudentDashboard`）

### 组件结构
单文件组件按以下顺序组织：

```vue
<template>
  <!-- 模板内容 -->
</template>

<script setup lang="ts">
// 脚本内容
</script>

<style scoped lang="scss">
/* 样式内容 */
</style>
```

### 代码组织
- **API调用**: 统一封装在 `src/api/index.js`（fetch + JWT）
- **类型定义**: 后端 DTO / 前端接口返回结构见 `docs/01-需求文档.md` 数据字典

## 目录结构

```
src/
├── views/          # 页面组件
├── components/     # 通用组件
├── router/         # 路由配置 + 角色守卫
├── store/          # Pinia（user/data）
├── api/            # 后端接口封装
├── lib/            # 纯函数（score 计算，单测）
├── styles/         # 全局样式
└── utils/          # 工具函数
```

## 开发注意事项

1. **权限控制**: 所有路由和功能必须根据用户角色进行权限控制
2. **响应式设计**: 确保页面在1024px及以上分辨率下正常显示
3. **表单验证**: 所有表单必须进行前端验证，包括必填项和格式校验
4. **用户体验**: 必须提供空状态提示和加载状态反馈
5. **错误处理**: 避免在控制台输出error级别的日志，做好异常捕获
6. **路由管理**: 确保所有路由跳转正常，避免404或权限错误

## 开发流程

本项目遵循**CC全流程指南的7步开发法**：

1. **环境准备**：技术栈选型 + 创建项目 + 安装依赖 + 编写本CLAUDE.md
2. **Skill准备**：安装 product-manager、requirement-writer、frontend-design、testai 到 `.claude/skills/`
3. **需求探讨**：让CC扮演产品经理，主动追问需求细节，输出产品定义卡片和信息架构
4. **PRD编写**：收敛为两篇文档：`docs/01-需求文档.md`（需求/数据字典/算法/验收）+ `docs/02-开发文档.md`（架构/接口/数据库/运行指南/过程管理）
5. **UI风格确定**：让CC生成3套HTML demo方案，团队投票选定一套，封装为 `ui-design-system` Skill
6. **前端开发**：按P0→P1优先级，逐页面开发（每页对照 `docs/01-需求文档.md` 功能需求）
7. **测试驱动验收**：用 `testai` Skill做页面体检，获取精准修复Prompt，一次改对


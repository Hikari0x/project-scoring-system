/**
 * 与后端 DTO 对齐的类型定义（对应 service/dto 包）。
 * 字段名与后端 record 序列化结果一致，多余字段后端不下发，这里按需保留。
 */

/** 对外用户视图（不暴露密码） */
export interface UserView {
  id: number;
  username: string;
  name: string;
  role: string; // TEACHER / STUDENT
}

/** 登录 / 注册响应：JWT + 用户信息 */
export interface LoginResponse {
  token: string;
  user: UserView;
}

/** 登录请求体（对应后端 LoginRequest） */
export interface LoginRequest {
  username: string;
  password: string;
  role: string;
}

/** 注册请求体（对应后端 RegisterRequest） */
export interface RegisterRequest {
  username: string;
  password: string;
}

/** 列表页跳转详情的路由参数 */
export interface ProjectRouteParams {
  projectId: number;
}

/** 统一响应包：code=0 成功；非 0 抛错，message 直接展示 */
export interface ApiResponse<T> {
  code: number;
  message: string;
  data: T | null;
}

/** 项目状态机（对应 ProjectStatus） */
export type ProjectStatus = 'IMPORTED' | 'IN_REVIEW' | 'PENDING' | 'SCORING' | 'FINISHED';

/** 沙箱运行状态（对应 RunStatus） */
export type RunStatus = 'NOT_STARTED' | 'STARTING' | 'RUNNING' | 'STOPPED' | 'FAILED';

/** 模板维度行：维度名 + 权重（百分比整数），对应 TemplateItemView */
export interface TemplateItemView {
  id: number;
  dimensionName: string;
  weight: number;
}

/** 项目列表项 / 详情视图（对应 ProjectView）。
 *  reviewScore / reviewNote / runCommand 仅教师视角下发（服务层按角色置空），学生端不下发。 */
export interface ProjectView {
  id: number;
  title: string;
  description?: string;
  repoUrl?: string;
  status: ProjectStatus;
  publisherName?: string;
  createdAt?: string;
  closedAt?: string;
  scoringDeadline?: string;
  n: number;
  F?: number;
  runStatus?: RunStatus;
  runPort?: number;
  templateId?: number;
  templateItems?: TemplateItemView[];
  reviewScore?: number;
  reviewNote?: string;
  runCommand?: string;
  runnable?: boolean;
  builtin?: boolean;
}

/** 评分模板视图（对应 TemplateView）：模板名 + 维度与权重列表 */
export interface TemplateView {
  id: number;
  name: string;
  items: TemplateItemView[];
}

/** 学生得分排名行（对应 RankingRow）：按累计准确度降序，并列时参与项目数多者靠前 */
export interface RankingRow {
  id: number;
  name: string;
  count: number;
  accuracy?: number;
}

/** 教师账号视图（对应 TeacherAccountView） */
export interface TeacherAccountView {
  id: number;
  username: string;
  name: string;
  role: string;
  createdAt?: string;
}

/** 教师视角的评分明细维度行（对应 AdminScoreItem） */
export interface AdminScoreItem {
  dimensionName: string;
  value: number;
}

/** 评分明细（教师查看项目评分用，对应 ScoreView） */
export interface ScoreView {
  projectId: number;
  userId: number;
  userName: string;
  totalScore?: number;
  items: AdminScoreItem[];
  updatedAt?: string;
}

/** 单维度分值提交（对应 ScoreItemRequest）：项目维度快照 id + 0~100 整数 */
export interface ScoreItemRequest {
  projectTemplateItemId: number;
  value: number;
}

/** 教师内部评测请求（对应 ReviewRequest）：逐维度打分 + 评测意见 */
export interface ReviewRequest {
  items: ScoreItemRequest[];
  note?: string;
}

/** 模板权重微调（对应 ImportProjectRequest.WeightOverride） */
export interface WeightOverride {
  templateItemId: number;
  weight: number;
}

/** 添加 Git 项目请求（对应 ImportProjectRequest）。
 *  标题/描述选填：留空时后端自动获取（仓库名 / README 首段）。 */
export interface ImportProjectRequest {
  repoUrl: string;
  title?: string;
  description?: string;
  templateId: number;
  weights?: WeightOverride[];
}

/** 开启评分请求（对应 OpenScoringRequest）：deadline 空 = 不限时（手动关闭才结束） */
export interface OpenScoringRequest {
  deadline?: string;
}

/** HTTP 请求体联合类型（HttpUtil RequestOptions.body） */
export type RequestBody =
  LoginRequest |
  RegisterRequest |
  ImportProjectRequest |
  ReviewRequest |
  OpenScoringRequest;

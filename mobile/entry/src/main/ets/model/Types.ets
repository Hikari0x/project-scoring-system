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
 *  reviewScore / reviewNote / runCommand 仅教师可见，学生端不下发，故不在此建模。 */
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
  runnable?: boolean;
  builtin?: boolean;
}

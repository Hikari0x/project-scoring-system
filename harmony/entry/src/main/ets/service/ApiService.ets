import { http } from '@kit.NetworkKit';
import { HttpUtil } from './HttpUtil';
import { AuthStore } from '../store/AuthStore';
import {
  ImportProjectRequest,
  LoginRequest,
  LoginResponse,
  MyScoreResponse,
  OpenScoringRequest,
  ProjectView,
  RankingRow,
  RegisterRequest,
  RejectRequest,
  ReviewRequest,
  ScoreView,
  SubmitScoreRequest,
  TeacherAccountView,
  TemplateView,
  UserProjectRow,
  UserView
} from '../model/Types';

/**
 * 业务接口封装，完全复用后端 REST（不新增业务接口）。
 * 路由与 web/client/src/api/index.js 保持一致。
 */
export class ApiService {
  /** 登录：账号 + 密码 + 所选身份，后端校验身份与账号角色一致 */
  static login(username: string, password: string, role: string): Promise<LoginResponse> {
    const body: LoginRequest = { username: username, password: password, role: role };
    return HttpUtil.request<LoginResponse>('/api/login', {
      method: http.RequestMethod.POST,
      body: body
    });
  }

  /** 学生自助注册（注册成功即登录） */
  static register(username: string, password: string): Promise<LoginResponse> {
    const body: RegisterRequest = { username: username, password: password };
    return HttpUtil.request<LoginResponse>('/api/auth/register', {
      method: http.RequestMethod.POST,
      body: body
    });
  }

  /** 项目列表（学生视角：仅已发布项目；教师视角：全状态，含评测分/意见） */
  static listProjects(): Promise<ProjectView[]> {
    return HttpUtil.request<ProjectView[]>('/api/projects', { token: AuthStore.tokenValue });
  }

  /** 评分模板列表（导入项目时选择模板） */
  static getTemplates(): Promise<TemplateView[]> {
    return HttpUtil.request<TemplateView[]>('/api/templates', { token: AuthStore.tokenValue });
  }

  /** 添加 Git 项目（仅教师）：clone → 识别技术栈 → 状态 IMPORTED */
  static importProject(req: ImportProjectRequest): Promise<ProjectView> {
    return HttpUtil.request<ProjectView>('/api/teacher/projects/import', {
      method: http.RequestMethod.POST,
      body: req,
      token: AuthStore.tokenValue
    });
  }

  // ===== v1.22 学生提交项目与审核 =====

  /** 学生提交自己的 Git 项目：进入 AWAITING_REVIEW（待审核） */
  static submitStudentProject(req: ImportProjectRequest): Promise<ProjectView> {
    return HttpUtil.request<ProjectView>('/api/student/projects/import', {
      method: http.RequestMethod.POST,
      body: req,
      token: AuthStore.tokenValue
    });
  }

  /** 学生删除自己的项目（归属人校验在后端） */
  static deleteStudentProject(projectId: number): Promise<void> {
    return HttpUtil.request<void>(`/api/student/projects/${projectId}`, {
      method: http.RequestMethod.DELETE,
      token: AuthStore.tokenValue
    });
  }

  /** 教师删除项目（归属人本人或管理员可删，内置项目不可删；判定在后端） */
  static deleteTeacherProject(projectId: number): Promise<void> {
    return HttpUtil.request<void>(`/api/teacher/projects/${projectId}`, {
      method: http.RequestMethod.DELETE,
      token: AuthStore.tokenValue
    });
  }

  /** 学生重新提交被驳回的项目：REJECTED → AWAITING_REVIEW */
  static resubmitProject(projectId: number): Promise<ProjectView> {
    return HttpUtil.request<ProjectView>(`/api/student/projects/${projectId}/resubmit`, {
      method: http.RequestMethod.POST,
      token: AuthStore.tokenValue
    });
  }

  /** 教师对待审核项目打分（参考分，不阻断发布、不计 F） */
  static auditScore(projectId: number, req: ReviewRequest): Promise<ProjectView> {
    return HttpUtil.request<ProjectView>(`/api/projects/${projectId}/audit-score`, {
      method: http.RequestMethod.POST,
      body: req,
      token: AuthStore.tokenValue
    });
  }

  /** 教师审核通过：AWAITING_REVIEW → PENDING */
  static approveProject(projectId: number): Promise<ProjectView> {
    return HttpUtil.request<ProjectView>(`/api/projects/${projectId}/approve`, {
      method: http.RequestMethod.POST,
      token: AuthStore.tokenValue
    });
  }

  /** 教师审核驳回：AWAITING_REVIEW → REJECTED（须填原因） */
  static rejectProject(projectId: number, reason: string): Promise<ProjectView> {
    const body: RejectRequest = { reason: reason };
    return HttpUtil.request<ProjectView>(`/api/projects/${projectId}/reject`, {
      method: http.RequestMethod.POST,
      body: body,
      token: AuthStore.tokenValue
    });
  }

  /** 教师内部评测（仅教师）：总分 ≥60 发布（PENDING），<60 驳回可重评（IMPORTED） */
  static reviewProject(projectId: number, req: ReviewRequest): Promise<ProjectView> {
    return HttpUtil.request<ProjectView>(`/api/teacher/projects/${projectId}/review`, {
      method: http.RequestMethod.POST,
      body: req,
      token: AuthStore.tokenValue
    });
  }

  /** 开启评分（仅教师）：deadline 传空串 = 不限时（手动关闭才结束） */
  static openScoring(projectId: number, deadline: string): Promise<ProjectView> {
    const body: OpenScoringRequest = deadline ? { deadline: deadline } : {};
    return HttpUtil.request<ProjectView>(`/api/projects/${projectId}/open`, {
      method: http.RequestMethod.POST,
      body: body,
      token: AuthStore.tokenValue
    });
  }

  /** 关闭评分（仅教师）：F 冻结公布并计算每位评委准确度 */
  static closeScoring(projectId: number): Promise<ProjectView> {
    return HttpUtil.request<ProjectView>(`/api/projects/${projectId}/close`, {
      method: http.RequestMethod.POST,
      token: AuthStore.tokenValue
    });
  }

  /** 启动沙箱（教师任意项目；学生仅已发布项目） */
  static runProject(projectId: number): Promise<ProjectView> {
    return HttpUtil.request<ProjectView>(`/api/projects/${projectId}/run`, {
      method: http.RequestMethod.POST,
      token: AuthStore.tokenValue
    });
  }

  /** 回收沙箱（与打分解耦：任何时刻都可回收） */
  static stopProject(projectId: number): Promise<ProjectView> {
    return HttpUtil.request<ProjectView>(`/api/projects/${projectId}/stop`, {
      method: http.RequestMethod.POST,
      token: AuthStore.tokenValue
    });
  }

  /** 项目评分明细（仅教师） */
  static getProjectScores(projectId: number): Promise<ScoreView[]> {
    return HttpUtil.request<ScoreView[]>(`/api/projects/${projectId}/scores`, {
      token: AuthStore.tokenValue
    });
  }

  /** 项目 README 全文（v1.12 评分材料；学生仅已发布项目，无 README 404） */
  static getProjectReadme(projectId: number): Promise<string> {
    return HttpUtil.request<string>(`/api/projects/${projectId}/readme`, {
      token: AuthStore.tokenValue
    });
  }

  /** 我在此项目的评分（未打分返回 null；打分表单进入时预填） */
  static getMyScoreOfProject(projectId: number): Promise<UserProjectRow | null> {
    return HttpUtil.request<UserProjectRow | null>(`/api/projects/${projectId}/my-score`, {
      token: AuthStore.tokenValue
    });
  }

  /** 提交/更新维度打分（仅 SCORING 项目；重复提交为更新） */
  static submitScore(req: SubmitScoreRequest): Promise<ScoreView> {
    return HttpUtil.request<ScoreView>('/api/scores', {
      method: http.RequestMethod.POST,
      body: req,
      token: AuthStore.tokenValue
    });
  }

  /** 我的得分：所有参与项目行（含实时 F/u）+ 累计准确度概览 */
  static getMyScore(): Promise<MyScoreResponse> {
    return HttpUtil.request<MyScoreResponse>('/api/users/me/score', {
      token: AuthStore.tokenValue
    });
  }

  /** 全员累计准确度排名（仅教师：u/排名不向学生公开） */
  static getRanking(): Promise<RankingRow[]> {
    return HttpUtil.request<RankingRow[]>('/api/users/ranking', { token: AuthStore.tokenValue });
  }

  /** 教师账号列表（仅教师） */
  static listTeachers(): Promise<TeacherAccountView[]> {
    return HttpUtil.request<TeacherAccountView[]>('/api/teacher/accounts', {
      token: AuthStore.tokenValue
    });
  }

  /** 创建教师账号（仅教师；账号 ≤20 字符、密码 4~20 字符） */
  static createTeacher(req: RegisterRequest): Promise<UserView> {
    return HttpUtil.request<UserView>('/api/teacher/accounts', {
      method: http.RequestMethod.POST,
      body: req,
      token: AuthStore.tokenValue
    });
  }
}

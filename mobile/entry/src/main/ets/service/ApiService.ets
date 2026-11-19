import { http } from '@kit.NetworkKit';
import { HttpUtil } from './HttpUtil';
import { AuthStore } from '../store/AuthStore';
import { LoginRequest, LoginResponse, ProjectView, RegisterRequest } from '../model/Types';

/**
 * 业务接口封装，完全复用后端 REST（不新增业务接口）。
 * 路由与 web/client/src/api/index.js 保持一致；待接页面在下方预留注释位置。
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

  /** 项目测试列表（学生视角：仅已发布项目） */
  static listProjects(): Promise<ProjectView[]> {
    return HttpUtil.request<ProjectView[]>('/api/projects', { token: AuthStore.tokenValue });
  }

  // TODO(下一轮)：GET  /api/templates                       评分模板（打分表单渲染）
  // TODO(下一轮)：GET  /api/projects/{id}/scores            项目评分明细（教师视角，移动端一般不用）
  // TODO(下一轮)：GET  /api/projects/{id}/my-score          我在此项目的评分（预填打分表单）
  // TODO(下一轮)：POST /api/projects/{id}/run               启动沙箱
  // TODO(下一轮)：POST /api/projects/{id}/stop              回收沙箱
  // TODO(下一轮)：POST /api/scores                          提交/更新维度打分
  // TODO(下一轮)：GET  /api/users/me/score                  我的得分（MinePage）
}

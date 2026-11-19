import { http } from '@kit.NetworkKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { API_BASE } from '../config/ApiConfig';
import { ApiResponse, LoginRequest, RegisterRequest } from '../model/Types';
import { Logger } from '../common/Logger';
import { CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS } from '../common/Constants';

const TAG: string = 'HttpUtil';

/** 业务 / 网络错误：status 为 HTTP 状态码、业务错误码或 -1（网络层） */
export class HttpError extends Error {
  status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

export interface RequestOptions {
  method?: http.RequestMethod;
  body?: LoginRequest | RegisterRequest;
  token?: string;
}

/**
 * 网络层唯一出口：统一注入 Authorization、解析统一响应包 { code, message, data }。
 * - 401：优先展示后端 envelope.message（登录页"账号或密码错误"不会被覆盖成"登录已过期"）；
 * - 非 2xx / code !== 0：抛 HttpError(message)，页面直接展示；
 * - 网络异常：按错误码映射为可读文案。
 */
export class HttpUtil {
  static async request<T>(path: string, options: RequestOptions = {}): Promise<T> {
    const client = http.createHttp();
    const method: http.RequestMethod = options.method ?? http.RequestMethod.GET;
    const header: Record<string, string> = { 'Content-Type': 'application/json' };
    if (options.token) {
      header['Authorization'] = `Bearer ${options.token}`;
    }
    try {
      const response = await client.request(API_BASE + path, {
        method: method,
        header: header,
        extraData: options.body ? JSON.stringify(options.body) : undefined,
        expectDataType: http.HttpDataType.STRING,
        usingCache: false,
        connectTimeout: CONNECT_TIMEOUT_MS,
        readTimeout: READ_TIMEOUT_MS
      });

      const status: number = response.responseCode as number;
      let envelope: ApiResponse<T> | null = null;
      const text: string = typeof response.result === 'string' ? response.result : '';
      if (text.trim().length > 0) {
        try {
          envelope = JSON.parse(text) as ApiResponse<T>;
        } catch (parseErr) {
          Logger.error(TAG, `响应不是合法 JSON: ${path}`);
          throw new HttpError(status, '服务响应格式异常，请稍后重试');
        }
      }

      if (status === 401) {
        throw new HttpError(401, envelope ? envelope.message : '登录已过期，请重新登录');
      }
      if (status < 200 || status >= 300) {
        throw new HttpError(status, envelope ? envelope.message : `服务返回 ${status}`);
      }
      if (!envelope) {
        throw new HttpError(status, '响应格式异常');
      }
      if (envelope.code !== 0) {
        throw new HttpError(envelope.code, envelope.message || '请求失败');
      }
      return envelope.data as T;
    } catch (error) {
      if (error instanceof HttpError) {
        Logger.warn(TAG, `${method} ${path} -> ${error.status}: ${error.message}`);
        throw error;
      }
      const be = error as BusinessError;
      if (be.code === 2300006) {
        throw new HttpError(-1, '网络连接超时，请检查后端与网络');
      }
      Logger.error(TAG, `网络异常 ${method} ${path}: code=${be.code} message=${be.message}`);
      throw new HttpError(-1, '网络请求失败，请稍后重试');
    } finally {
      client.destroy();
    }
  }
}

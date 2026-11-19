/**
 * 主题色板，与 Web 端 theme.css 对齐。
 * 页面不直接写十六进制色值，统一从这里取。
 */
export interface ThemeColor {
  primary: string;
  primaryDark: string;
  primarySoft: string;
  success: string;
  warning: string;
  danger: string;
  muted: string;
  bg: string;
  card: string;
  border: string;
  text: string;
  textLight: string;
}

export const COLOR: ThemeColor = {
  primary: '#3B82F6',
  primaryDark: '#2563EB',
  primarySoft: '#EFF6FF',
  success: '#16A34A',
  warning: '#F59E0B',
  danger: '#EF4444',
  muted: '#9CA3AF',
  bg: '#F5F6FA',
  card: '#FFFFFF',
  border: '#E5E7EB',
  text: '#1F2937',
  textLight: '#6B7280'
};

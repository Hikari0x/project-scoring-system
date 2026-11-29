export interface TagMeta {
  label: string;
  bg: string;
  fg: string;
}

/** 状态 → 标签/配色；导出供 ohosTest 断言（与 Web StatusTag.vue 逐字对齐） */
export function statusMeta(status: string): TagMeta {
  switch (status) {
    case 'IMPORTED':
      return { label: '已导入', bg: '#E5E7EB', fg: '#4B5563' };
    case 'IN_REVIEW':
      return { label: '评测中', bg: '#EDE9FE', fg: '#6D28D9' };
    case 'AWAITING_REVIEW':
      return { label: '待审核', bg: '#DBEAFE', fg: '#1D4ED8' };
    case 'REJECTED':
      return { label: '已驳回', bg: '#FEE2E2', fg: '#B91C1C' };
    case 'PENDING':
      return { label: '待评分', bg: '#FEF3C7', fg: '#B45309' };
    case 'SCORING':
      return { label: '评分中', bg: '#DCFCE7', fg: '#166534' };
    case 'FINISHED':
      return { label: '已结束', bg: '#E5E7EB', fg: '#4B5563' };
    case 'NOT_STARTED':
      return { label: '未运行', bg: '#F3F4F6', fg: '#6B7280' };
    case 'STARTING':
      return { label: '启动中', bg: '#DBEAFE', fg: '#1D4ED8' };
    case 'RUNNING':
      return { label: '运行中', bg: '#D1FAE5', fg: '#047857' };
    case 'STOPPED':
      return { label: '已回收', bg: '#F3F4F6', fg: '#6B7280' };
    case 'FAILED':
      return { label: '启动失败', bg: '#FEE2E2', fg: '#B91C1C' };
    default:
      return { label: status, bg: '#F3F4F6', fg: '#6B7280' };
  }
}

/** 项目状态标签，配色与 Web 端 StatusTag.vue 对齐 */
@Component
export struct StatusTag {
  @Prop status: string = '';

  build() {
    Text(statusMeta(this.status).label)
      .fontSize(12)
      .fontColor(statusMeta(this.status).fg)
      .backgroundColor(statusMeta(this.status).bg)
      .padding({ left: 8, right: 8, top: 3, bottom: 3 })
      .borderRadius(6)
  }
}

import { promptAction } from '@kit.ArkUI';
import { ApiService } from '../service/ApiService';
import { AuthStore } from '../store/AuthStore';
import { HttpError } from '../service/HttpUtil';
import { ProjectRouteParams, ProjectView } from '../model/Types';
import { StatusTag } from '../components/StatusTag';
import { COLOR } from '../common/Theme';

/**
 * 项目测试列表（学生视角，仅已发布项目）。
 * - 下拉刷新；请求序号守卫，避免快速刷新时旧响应覆盖新列表；
 * - 401（登录过期）自动清理登录态并回登录页；
 * - 空态 / 错误态 / 首屏加载分别有对应展示；退出登录二次确认防误触。
 */
@Entry
@Component
struct ProjectListPage {
  @State projects: ProjectView[] = [];
  @State loading: boolean = false;
  @State error: string = '';

  /** 请求序号：仅最新一次响应允许落地，防止竞态覆盖 */
  private requestSeq: number = 0;

  private async load(): Promise<void> {
    const seq: number = ++this.requestSeq;
    this.loading = true;
    this.error = '';
    try {
      const data: ProjectView[] = await ApiService.listProjects();
      if (seq !== this.requestSeq) {
        return;
      }
      this.projects = data;
    } catch (e) {
      if (seq !== this.requestSeq) {
        return;
      }
      if (e instanceof HttpError && e.status === 401) {
        await this.forceLogout();
        return;
      }
      this.error = e instanceof Error ? e.message : '加载失败';
    } finally {
      if (seq === this.requestSeq) {
        this.loading = false;
      }
    }
  }

  aboutToAppear(): void {
    this.load();
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private async confirmLogout(): Promise<void> {
    const result = await promptAction.showDialog({
      title: '退出登录？',
      message: '退出后需重新登录才能查看项目列表。',
      buttons: [
        { text: '取消', color: COLOR.textLight },
        { text: '退出', color: COLOR.danger }
      ]
    });
    if (result.index === 1) {
      await this.forceLogout();
    }
  }

  private openDetail(id: number): void {
    const params: ProjectRouteParams = { projectId: id };
    this.getUIContext().getRouter().pushUrl({ url: 'pages/ProjectDetailPage', params: params });
  }

  /** F 后状态提示，与 Web Score.vue 的 fHint 对齐 */
  private fHint(item: ProjectView): string {
    if (item.status === 'PENDING') {
      return '（待开启评分）';
    }
    if (item.status === 'FINISHED') {
      return '（评分已结束，数值已冻结）';
    }
    return item.F === undefined ? '（评分中，提交打分后可查看实时 F）' : '（评分中，实时更新）';
  }

  /** 截止时间格式化：后端 LocalDateTime 带微秒，只展示到分钟（YYYY-MM-DD HH:mm） */
  private fmtDeadline(s?: string): string {
    return s ? String(s).replace('T', ' ').slice(0, 16) : '';
  }

  build() {
    Column() {
      Row() {
        Text('项目测试与评分')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor(COLOR.text)
        Blank()
        Text(AuthStore.currentUser?.username ?? '')
          .fontSize(14)
          .fontColor(COLOR.textLight)
        Text('我的得分')
          .fontSize(14)
          .fontColor(COLOR.primary)
          .margin({ left: 12 })
          .onClick(() => { this.getUIContext().getRouter().pushUrl({ url: 'pages/MinePage' }); })
        Text('退出')
          .fontSize(14)
          .fontColor(COLOR.primary)
          .margin({ left: 12 })
          .onClick(() => { this.confirmLogout(); })
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 12, bottom: 12 })

      Refresh({ refreshing: this.loading }) {
        Column() {
          if (this.loading && this.projects.length === 0) {
            LoadingProgress()
              .width(40)
              .height(40)
              .color(COLOR.primary)
              .layoutWeight(1)
          } else if (this.error && this.projects.length === 0) {
            Column({ space: 12 }) {
              Text(this.error)
                .fontColor(COLOR.danger)
                .textAlign(TextAlign.Center)
              Button('重试')
                .onClick(() => { this.load(); })
            }
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
            .width('100%')
          } else if (this.projects.length === 0) {
            Column() {
              Text('暂无已发布的测试项目')
                .fontColor(COLOR.textLight)
            }
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
            .width('100%')
          } else {
            List({ space: 12 }) {
              ForEach(this.projects, (item: ProjectView) => {
                ListItem() {
                  this.ProjectCard(item)
                }
              }, (item: ProjectView) => item.id.toString())
            }
            .layoutWeight(1)
            .padding({ left: 16, right: 16, bottom: 16 })
          }
        }
        .width('100%')
        .layoutWeight(1)
      }
      .onRefreshing(() => { this.load(); })
      .layoutWeight(1)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }

  @Builder ProjectCard(item: ProjectView) {
    Column({ space: 8 }) {
      Row({ space: 10 }) {
        Text(item.title)
          .fontSize(16)
          .fontWeight(FontWeight.Medium)
          .fontColor(COLOR.text)
          .layoutWeight(1)
        StatusTag({ status: item.status })
        Text(`（${item.n} 人评分）`)
          .fontSize(13)
          .fontColor(COLOR.textLight)
      }
      if (item.description) {
        Text(item.description)
          .fontSize(14)
          .fontColor(COLOR.textLight)
          .maxLines(2)
      }
      Row({ space: 8 }) {
        Text('项目最终成绩 F：')
          .fontSize(14)
          .fontColor(COLOR.textLight)
        Text(item.F === undefined ? '—' : item.F.toFixed(1))
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor(COLOR.primary)
        Text(this.fHint(item))
          .fontSize(13)
          .fontColor(COLOR.textLight)
      }
      if (item.status === 'SCORING' && item.scoringDeadline) {
        Text(`评分截止：${this.fmtDeadline(item.scoringDeadline)}（到期自动结束）`)
          .fontSize(13)
          .fontColor(COLOR.textLight)
      }
      if (item.runStatus) {
        Row({ space: 8 }) {
          Text('沙箱：')
            .fontSize(14)
            .fontColor(COLOR.textLight)
          StatusTag({ status: item.runStatus })
        }
      }
    }
    .width('100%')
    .padding(14)
    .backgroundColor(COLOR.card)
    .borderRadius(12)
    .onClick(() => { this.openDetail(item.id); })
  }
}

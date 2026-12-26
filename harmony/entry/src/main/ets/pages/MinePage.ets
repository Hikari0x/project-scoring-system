import { ApiService } from '../service/ApiService';
import { AuthStore } from '../store/AuthStore';
import { LoadGuard, errText, isUnauthorized } from '../common/PageLoad';
import { MyScoreResponse, MySummary, ProjectRouteParams, UserProjectRow } from '../model/Types';
import { PageHeader } from '../components/PageHeader';
import { StatusTag } from '../components/StatusTag';
import { ListStateView } from '../components/ListStateView';
import { COLOR } from '../common/Theme';
import { contentKey } from '../common/Format';

/**
 * 我的得分页（学生端）：GET /api/users/me/score。
 * - 顶部概览卡：参与已结束项目数 + 累计准确度；
 * - 行卡：我的加权总分 / 项目成绩 F / 我的准确度 u（评分中实时，已结束冻结）；
 * - 点行卡进项目详情；空态 / 错误态 / 首屏加载分支完备；
 * - 401（登录过期）自动清理登录态并回登录页。
 */
@Entry
@Component
struct MinePage {
  @State rows: UserProjectRow[] = [];
  @State summary: MySummary | null = null;
  @State loading: boolean = false;
  @State error: string = '';

  private guard: LoadGuard = new LoadGuard();

  onPageShow(): void {
    this.load();
  }

  private async load(): Promise<void> {
    const seq: number = this.guard.begin();
    this.loading = true;
    this.error = '';
    try {
      const resp: MyScoreResponse = await ApiService.getMyScore();
      if (this.guard.isStale(seq)) {
        return;
      }
      this.rows = resp.rows;
      this.summary = resp.summary;
    } catch (e) {
      if (this.guard.isStale(seq)) {
        return;
      }
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      this.error = errText(e, '加载失败');
    } finally {
      if (!this.guard.isStale(seq)) {
        this.loading = false;
      }
    }
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private openDetail(projectId: number): void {
    const params: ProjectRouteParams = { projectId: projectId };
    this.getUIContext().getRouter().pushUrl({ url: 'pages/ProjectDetailPage', params: params });
  }

  /** F 提示：已结束冻结公布；评分中已提交实时可见 */
  private fHint(row: UserProjectRow): string {
    if (row.status === 'FINISHED') {
      return '（已冻结）';
    }
    if (row.status === 'SCORING') {
      return row.F !== undefined ? '（实时更新）' : '（评分中）';
    }
    return '';
  }

  /** u（打分准确度）：仅已结束项目可计算 */
  private uText(row: UserProjectRow): string {
    return row.u !== undefined ? row.u.toFixed(1) : '—';
  }

  @Builder SummaryCard() {
    Column({ space: 8 }) {
      Text('累计概览')
        .fontSize(15)
        .fontWeight(FontWeight.Medium)
        .fontColor(COLOR.text)
        .width('100%')
      Row({ space: 16 }) {
        Column({ space: 2 }) {
          Text(this.summary ? `${this.summary.count}` : '—')
            .fontSize(22)
            .fontWeight(FontWeight.Bold)
            .fontColor(COLOR.primary)
          Text('参与已结束项目')
            .fontSize(12)
            .fontColor(COLOR.textLight)
        }
        .alignItems(HorizontalAlign.Center)
        .layoutWeight(1)

        Column({ space: 2 }) {
          Text(this.summary && this.summary.accuracy !== undefined ? this.summary.accuracy.toFixed(1) : '—')
            .fontSize(22)
            .fontWeight(FontWeight.Bold)
            .fontColor(COLOR.primary)
          Text('累计打分准确度')
            .fontSize(12)
            .fontColor(COLOR.textLight)
        }
        .alignItems(HorizontalAlign.Center)
        .layoutWeight(1)
      }
      .width('100%')
    }
    .width('100%')
    .padding(14)
    .backgroundColor(COLOR.card)
    .borderRadius(12)
  }

  @Builder ScoreRow(row: UserProjectRow) {
    Column({ space: 8 }) {
      Row({ space: 8 }) {
        Text(row.title)
          .fontSize(15)
          .fontWeight(FontWeight.Medium)
          .fontColor(COLOR.text)
          .layoutWeight(1)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        StatusTag({ status: row.status })
      }
      .width('100%')

      Flex({ direction: FlexDirection.Row, wrap: FlexWrap.Wrap }) {
        Text(`我的总分：${row.myTotal !== undefined ? row.myTotal.toFixed(1) : '—'}`)
          .fontSize(13)
          .fontColor(COLOR.text)
          .margin({ right: 12 })
        Text(`F：${row.F !== undefined ? row.F.toFixed(1) : '—'}`)
          .fontSize(13)
          .fontColor(COLOR.primary)
          .margin({ right: 12 })
        Text(this.fHint(row))
          .fontSize(12)
          .fontColor(COLOR.textLight)
      }
      .width('100%')

      Flex({ direction: FlexDirection.Row, wrap: FlexWrap.Wrap }) {
        Text(`我的准确度 u：${this.uText(row)}`)
          .fontSize(13)
          .fontColor(COLOR.textLight)
          .margin({ right: 12 })
        if (row.myTotal === undefined) {
          Text('（未评分，记 0 分）')
            .fontSize(12)
            .fontColor(COLOR.textLight)
        } else if (row.status === 'FINISHED') {
          Text('（已冻结）')
            .fontSize(12)
            .fontColor(COLOR.textLight)
        }
      }
      .width('100%')
    }
    .width('100%')
    .padding(14)
    .backgroundColor(COLOR.card)
    .borderRadius(12)
    .onClick(() => { this.openDetail(row.projectId); })
  }

  build() {
    Column() {
      PageHeader({ pageTitle: '我的得分', onGoBack: () => { this.getUIContext().getRouter().back(); } })

      Refresh({ refreshing: this.loading }) {
        ListStateView({
          isLoading: this.loading,
          errorText: this.error,
          emptyText: '暂未参与任何项目评分，去项目列表打分吧',
          itemCount: this.rows.length,
          onRetry: () => {
            this.load();
          }
        }) {
          List({ space: 12 }) {
            ListItem() {
              this.SummaryCard()
            }
            ForEach(this.rows, (row: UserProjectRow) => {
              ListItem() {
                this.ScoreRow(row)
              }
            }, (row: UserProjectRow) => contentKey(row))
          }
          .layoutWeight(1)
          .padding({ left: 16, right: 16, bottom: 16 })
        }
      }
      .onRefreshing(() => { this.load(); })
      .layoutWeight(1)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }
}

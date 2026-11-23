import { ApiService } from '../../service/ApiService';
import { AuthStore } from '../../store/AuthStore';
import { RankingRow } from '../../model/Types';
import { COLOR } from '../../common/Theme';
import { LoadGuard, errText, isUnauthorized } from '../../common/PageLoad';
import { PageHeader } from '../../components/PageHeader';
import { ListStateView } from '../../components/ListStateView';
import { contentKey } from '../../common/Format';

/**
 * 学生得分排名（仅教师）：按累计准确度降序，并列时参与项目数多者靠前。
 * 排名不向学生公开；准确度为学生评分与最终 F 的累计吻合程度。
 */
@Entry
@Component
struct TeacherRankingPage {
  @State rows: RankingRow[] = [];
  @State loading: boolean = false;
  @State error: string = '';

  private guard: LoadGuard = new LoadGuard();

  aboutToAppear(): void {
    this.load();
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private async load(): Promise<void> {
    const seq: number = this.guard.begin();
    this.loading = true;
    this.error = '';
    try {
      const data: RankingRow[] = await ApiService.getRanking();
      if (this.guard.isStale(seq)) {
        return;
      }
      this.rows = data;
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

  /** 准确度展示：与 Web 端 fmtAcc 对齐（null → 暂无数据） */
  private accuracyText(r: RankingRow): string {
    if (r.accuracy === undefined || r.accuracy === null) {
      return '暂无数据';
    }
    return r.accuracy.toFixed(1);
  }

  build() {
    Column() {
      PageHeader({
        pageTitle: '学生得分排名',
        onGoBack: () => {
          this.getUIContext().getRouter().back();
        }
      })

      Text('按累计准确度降序，并列时参与项目数多者靠前。')
        .fontSize(13)
        .fontColor(COLOR.textLight)
        .width('100%')
        .padding({ left: 16, right: 16, bottom: 8 })

      Refresh({ refreshing: this.loading }) {
        ListStateView({
          isLoading: this.loading,
          errorText: this.error,
          emptyText: '暂无学生得分数据',
          itemCount: this.rows.length,
          onRetry: () => {
            this.load();
          }
        }) {
          List({ space: 10 }) {
            ForEach(this.rows, (r: RankingRow, idx: number) => {
              ListItem() {
                Row({ space: 10 }) {
                  Text(`#${idx + 1}`)
                    .fontSize(15)
                    .fontWeight(FontWeight.Bold)
                    .fontColor(idx === 0 ? COLOR.warning : COLOR.textLight)
                    .width(40)
                  Text(r.name)
                    .fontSize(15)
                    .fontWeight(FontWeight.Medium)
                    .fontColor(COLOR.text)
                    .layoutWeight(1)
                  Text(`${r.count} 个项目`)
                    .fontSize(13)
                    .fontColor(COLOR.textLight)
                  Text(this.accuracyText(r))
                    .fontSize(15)
                    .fontWeight(FontWeight.Bold)
                    .fontColor(COLOR.primary)
                }
                .width('100%')
                .padding(14)
                .backgroundColor(COLOR.card)
                .borderRadius(12)
              }
            }, (r: RankingRow) => contentKey(r))
          }
          .layoutWeight(1)
          .padding({ left: 16, right: 16, bottom: 16 })
        }
      }
      .onRefreshing(() => {
        this.load();
      })
      .layoutWeight(1)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }
}

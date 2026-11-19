import { ApiService } from '../../service/ApiService';
import { AuthStore } from '../../store/AuthStore';
import { HttpError } from '../../service/HttpUtil';
import { RankingRow } from '../../model/Types';
import { COLOR } from '../../common/Theme';

/**
 * 学生得分排名（仅教师）：按累计准确度降序，并列时参与项目数多者靠前。
 * u / 排名不向学生公开；准确度为学生评分与最终 F 的累计吻合程度。
 */
@Entry
@Component
struct TeacherRankingPage {
  @State rows: RankingRow[] = [];
  @State loading: boolean = false;
  @State error: string = '';

  /** 请求序号：仅最新一次响应允许落地，防止竞态覆盖 */
  private requestSeq: number = 0;

  aboutToAppear(): void {
    this.load();
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private async load(): Promise<void> {
    const seq: number = ++this.requestSeq;
    this.loading = true;
    this.error = '';
    try {
      const data: RankingRow[] = await ApiService.getRanking();
      if (seq !== this.requestSeq) {
        return;
      }
      this.rows = data;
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

  /** 准确度展示：与 Web 端 fmtAcc 对齐（null → 暂无数据） */
  private accuracyText(r: RankingRow): string {
    if (r.accuracy === undefined || r.accuracy === null) {
      return '暂无数据';
    }
    return r.accuracy.toFixed(1);
  }

  build() {
    Column() {
      Row() {
        Text('← 返回')
          .fontSize(14)
          .fontColor(COLOR.primary)
          .onClick(() => { this.getUIContext().getRouter().back(); })
        Blank()
        Text('学生得分排名')
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor(COLOR.text)
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 12, bottom: 8 })

      Text('按累计准确度降序，并列时参与项目数多者靠前。')
        .fontSize(13)
        .fontColor(COLOR.textLight)
        .width('100%')
        .padding({ left: 16, right: 16, bottom: 8 })

      Refresh({ refreshing: this.loading }) {
        Column() {
          if (this.loading && this.rows.length === 0) {
            LoadingProgress()
              .width(40)
              .height(40)
              .color(COLOR.primary)
              .layoutWeight(1)
          } else if (this.error && this.rows.length === 0) {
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
          } else if (this.rows.length === 0) {
            Column() {
              Text('暂无学生得分数据')
                .fontColor(COLOR.textLight)
            }
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
            .width('100%')
          } else {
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
              }, (r: RankingRow) => r.id.toString())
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
}
